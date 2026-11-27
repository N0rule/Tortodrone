package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneContent;

/**
 * A targeting monster must notice a knight inside its activation radius, must walk to the
 * reach it can use rather than the range of the mode drawn for this beat, and must keep
 * closing while a native monstrous movement attack plays.
 */
public final class MonsterApproachTest {
    private MonsterApproachTest() {}

    public static void main(String[] args) throws Exception {
        activationRadiusIsTheNoticeDistance();
        pursuitStopsAtTheShortestReach();
        monstrousMovementKeepsClosingDuringItsAttack();
        System.out.println(
                "PASS: activation-radius acquisition, shortest-reach pursuit and movement during a monster attack (synthetic scene)");
    }

    private static void activationRadiusIsTheNoticeDistance() throws Exception {
        var fields = base();
        fields.putAll(Map.of(
                "activation-radius",
                "12",
                "targeting.kind",
                "single-path-attack",
                "targeting.expansion",
                "1",
                "targeting.evaluation",
                "500",
                "targeting.attack",
                "0",
                "targeting.interval",
                "0",
                "targeting.range",
                "1.5",
                "targeting.turn-snap",
                "0"));
        fields.putAll(attack(0, ""));
        var world = scene(fields);
        int id = world.actors().getFirst().id();
        // The native shape expansion alone only reaches one world unit past the body.
        for (int stamp = 1000; stamp <= 1500; stamp += 50) world.advance(stamp, List.of(player(20, 0)));
        check(world.actor(id).x() == 0, "a knight outside the activation radius is not noticed");
        check(world.band(id) == SceneMonsterBand.DORMANT, "and the monster stays asleep");
        for (int stamp = 1550; stamp <= 3550; stamp += 50) world.advance(stamp, List.of(player(10, 0)));
        check(world.band(id) == SceneMonsterBand.ENGAGED, "a knight inside the activation radius is acquired");
        check(world.actor(id).x() > 4, "and the monster walks toward the knight instead of idling");
    }

    private static void pursuitStopsAtTheShortestReach() throws Exception {
        var fields = base();
        fields.putAll(Map.of("activation-radius", "20", "targeting.kind", "weighted-path-attacks"));
        fields.put("targeting.expansion", "1");
        fields.put("targeting.evaluation", "500");
        fields.put("targeting.interval", "0");
        fields.put(
                "targeting.modes",
                Json.stringify(List.of(
                        Map.of(
                                "attack", 0,
                                "minimum", 0,
                                "maximum", 1000,
                                "range", 1.5,
                                "weight", 1,
                                "faces", true,
                                "turn-snap", 0,
                                "interval", 2000),
                        Map.of(
                                "attack", 1,
                                "minimum", 5,
                                "maximum", 1000,
                                "range", 12,
                                "weight", 100,
                                "faces", false,
                                "turn-snap", 0,
                                "interval", 2000))));
        fields.putAll(attack(0, ""));
        fields.putAll(attack(1, ""));
        var world = scene(fields);
        int id = world.actors().getFirst().id();
        // Eight units: only the long mode can fire, and it must not freeze the approach.
        for (int stamp = 1000; stamp <= 4000; stamp += 50) world.advance(stamp, List.of(player(8, 0)));
        check(
                Math.hypot(world.actor(id).x() - 8, world.actor(id).y()) <= 2,
                "a charge-only draw still closes to the shortest reach the monster owns");
    }

    private static void monstrousMovementKeepsClosingDuringItsAttack() throws Exception {
        var fields = base();
        fields.putAll(Map.of(
                "activation-radius",
                "20",
                "targeting.kind",
                "single-path-attack",
                "targeting.expansion",
                "1",
                "targeting.evaluation",
                "500",
                "targeting.attack",
                "0",
                "targeting.interval",
                "10000",
                "targeting.range",
                "1.5",
                "targeting.turn-snap",
                "0"));
        fields.putAll(attack(0, "true"));
        fields.put("attack.0.clear", "500");
        var world = scene(fields);
        int id = world.actors().getFirst().id();
        boolean attacked = false;
        double closest = Double.MAX_VALUE, closestWhileAttacking = Double.MAX_VALUE;
        for (int stamp = 1000; stamp <= 6000; stamp += 50) {
            world.advance(stamp, List.of(player(5, 0)));
            double distance =
                    Math.hypot(world.actor(id).x() - 5, world.actor(id).y());
            closest = Math.min(closest, distance);
            if (world.actor(id).activity() >= 4) {
                attacked = true;
                closestWhileAttacking = Math.min(closestWhileAttacking, distance);
            }
        }
        check(attacked, "the monster bites once it reaches its range");
        // The bite's own reach stops a stationary monster at two centre units; a monstrous
        // movement attack keeps pressing past it.
        check(closest < 1.9, "a monstrous movement attack keeps closing instead of standing still");
        check(closestWhileAttacking <= closest + .001, "the closing happens while the attack plays, not after it");
    }

    private static Map<String, String> base() {
        var fields = new HashMap<String, String>();
        fields.putAll(Map.of(
                "config",
                "Fixture/Approach",
                "kind",
                "Monster",
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Monster",
                "health",
                "100",
                "damage-mask",
                "2",
                "radius",
                ".4",
                "speed",
                "4",
                "turn-rate",
                "100"));
        return fields;
    }

    private static Map<String, String> attack(int slot, String monstrousMovement) {
        var fields = new HashMap<String, String>();
        fields.put("attack." + slot + ".land", "0");
        fields.put("attack." + slot + ".clear", "100");
        fields.put("attack." + slot + ".fire-speed", "1");
        fields.put("attack." + slot + ".fires", "");
        if (!monstrousMovement.isEmpty()) fields.put("attack." + slot + ".monster-movement", monstrousMovement);
        return fields;
    }

    private static SceneEntities scene(Map<String, String> fields) throws Exception {
        var content = new SceneContent(
                List.of(new SceneContent.Entry("monster", 0, 0, 0, new SceneContent.Spec(fields))), Map.of());
        return new SceneEntities(content, SceneWeaponsTest.openTerrain());
    }

    private static ActorState player(float x, float y) {
        return new ActorState(
                219, 1001, "Fixture", 256, 1, x, y, 0, 0, 0, new StarterCatalog.Model("Fixture", Map.of()));
    }
}
