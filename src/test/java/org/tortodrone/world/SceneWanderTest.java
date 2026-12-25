package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneWander;

public final class SceneWanderTest {
    public static void main(String[] args) throws Exception {
        constantWander();
        uniformAgentWander();
        pausesBeforeWalking();
        authoredAgentWander();
        System.out.println(
                "PASS: native idle wander, turn/speed integration, body collision, deterministic clock/random source, scene isolation, agent wander, uniform intervals, rotation pauses and invalid-policy refusal");
    }

    private static void constantWander() throws Exception {
        var fields = actor("Monster", "com.threerings.projectx.dungeon.data.actor.Monster");
        fields.putAll(Map.of("wander.kind", "uniform-circle", "wander.radius", "50", "wander.evaluation", "2000"));
        var world = scene(fields);
        var peer = scene(fields, 42);
        float x = 0, y = 0;
        boolean moved = false, turned = false;
        for (int stamp = 1000; stamp <= 11000; stamp += 50) {
            world.advance(stamp, List.of());
            var actor = world.actors().getFirst();
            check(
                    Math.hypot(actor.x() - x, actor.y() - y) <= .101,
                    "wander integrates authored speed without teleportation");
            check(
                    Math.hypot(actor.x() - .2, actor.y() - 1.4) >= .999,
                    "native body collision prevents wandering through the wall");
            moved |= Math.hypot(actor.x(), actor.y()) > .2;
            turned |= Math.abs(actor.rotation()) > .2;
            x = actor.x();
            y = actor.y();
        }
        check(moved && turned, "idle native wander turns and moves");
        check(
                peer.actors().getFirst().x() == 0 && peer.actors().getFirst().y() == 0,
                "another scene owns its own idle movement state");
        for (int stamp = 1000; stamp <= 11000; stamp += 50) peer.advance(stamp, List.of());
        check(
                peer.actors().getFirst().x() == x && peer.actors().getFirst().y() == y,
                "an injected random source and scene clock reproduce the trajectory");
        try {
            new SceneWander(
                    Float.NaN,
                    new SceneWander.Interval(2000, 2000),
                    new SceneWander.Interval(0, 0),
                    new SceneWander.Interval(0, 0),
                    1);
            throw new AssertionError("Invalid wander radius accepted");
        } catch (IllegalArgumentException expected) {
        }
        fields.put("wander.kind", "unknown");
        try {
            SceneWander.read(new SceneContent.Spec(fields));
            throw new AssertionError("Unknown wander accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void uniformAgentWander() throws Exception {
        var fields = actor("Agent", "com.threerings.tudey.data.actor.Agent");
        fields.putAll(Map.of(
                "wander.kind",
                "uniform-circle",
                "wander.radius",
                "100",
                "wander.evaluation-min",
                "0",
                "wander.evaluation-max",
                "12000",
                "wander.pre-rotation-pause-min",
                "0",
                "wander.pre-rotation-pause-max",
                "4000",
                "wander.post-rotation-pause-min",
                "0",
                "wander.post-rotation-pause-max",
                "4000"));
        var world = scene(fields);
        boolean moved = false;
        for (int stamp = 1000; stamp <= 21000; stamp += 50) {
            world.advance(stamp, List.of());
            var actor = world.actors().getFirst();
            moved |= Math.hypot(actor.x(), actor.y()) > .2;
        }
        check(moved, "a native agent with authored wander moves in the scene tick");
        var withoutTurnRate = new HashMap<>(fields);
        withoutTurnRate.remove("turn-rate");
        try {
            SceneWander.read(new SceneContent.Spec(withoutTurnRate));
            throw new AssertionError("Agent wander without a stock turn rate was accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void authoredAgentWander() throws Exception {
        var content = org.tortodrone.resources.ContentManager.load(java.nio.file.Path.of("."));
        int agents = 0;
        for (var scene : content.scenes().scenes())
            for (var entry : scene.content().entries()) {
                var spec = entry.spec();
                if (!spec.text("kind", "").equals("Agent")) continue;
                var wander = SceneWander.read(spec);
                if (wander == null) continue;
                agents++;
                check(wander.turnRate() > 0, "every authored Agent wander carries the stock turn rate");
            }
        check(agents == 46, "all 46 authored Snipe agents carry a valid native wander policy");
    }

    private static void pausesBeforeWalking() throws Exception {
        var fields = actor("Agent", "com.threerings.tudey.data.actor.Agent");
        fields.putAll(Map.of(
                "wander.kind",
                "uniform-circle",
                "wander.radius",
                "100",
                "wander.evaluation",
                "1000",
                "wander.pre-rotation-pause",
                "1000",
                "wander.post-rotation-pause",
                "1000"));
        fields.put("turn-rate", "1000");
        var world = scene(fields);
        for (int stamp = 1000; stamp <= 2950; stamp += 50) world.advance(stamp, List.of());
        var actor = world.actors().getFirst();
        check(
                Math.hypot(actor.x(), actor.y()) == 0,
                "pre- and post-rotation pauses keep a native wanderer standing before it walks");
        for (int stamp = 3000; stamp <= 3100; stamp += 50) world.advance(stamp, List.of());
        actor = world.actors().getFirst();
        check(Math.hypot(actor.x(), actor.y()) > 0, "a native wanderer walks after both rotation pauses");
        var unmatched = new HashMap<>(fields);
        unmatched.remove("wander.evaluation");
        unmatched.put("wander.evaluation-min", "0");
        try {
            SceneWander.read(new SceneContent.Spec(unmatched));
            throw new AssertionError("A single wander interval bound was accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static Map<String, String> actor(String kind, String nativeType) throws Exception {
        var fields = new HashMap<String, String>();
        fields.putAll(Map.of(
                "native-type",
                nativeType,
                "kind",
                kind,
                "config",
                "Fixture/Wander",
                "speed",
                "2",
                "radius",
                ".4",
                "turn-rate",
                "6.2831855",
                "collision-flags",
                "8",
                "collision-mask",
                "1",
                "source-shape",
                shape(.4f)));
        if (kind.equals("Monster")) fields.put("health", "100");
        return fields;
    }

    private static SceneEntities scene(Map<String, String> fields) throws Exception {
        return scene(fields, 42);
    }

    private static SceneEntities scene(Map<String, String> fields, long seed) throws Exception {
        var wall = new SceneContent.Entry(
                "wall",
                .2f,
                1.4f,
                0,
                new SceneContent.Spec(Map.of(
                        "native-type",
                        "com.threerings.tudey.data.actor.Block",
                        "kind",
                        "Block",
                        "config",
                        "Fixture/Wall",
                        "radius",
                        ".6",
                        "collision-flags",
                        "1",
                        "source-shape",
                        shape(.6f))));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("wander", 0, 0, 0, new SceneContent.Spec(fields)), wall), Map.of());
        return new SceneEntities(content, SceneWeaponsTest.openTerrain(), SceneCollision.empty(), new Random(seed));
    }

    private static String shape(float radius) throws Exception {
        return FireCatalog.modelJson(new StarterCatalog.Model(
                "shape",
                Map.of(
                        "value",
                        new FireCatalog.DataValue(
                                "com.threerings.tudey.shape.config.ShapeConfig$Circle",
                                List.of(new FireCatalog.FieldValue("radius", "float", radius))))));
    }
}
