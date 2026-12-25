package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.resources.ContentManager;

/** A PvP death teleports on the five-second automatic revival to one authored spawn pad; a paid
 *  Spark revival still happens where the corpse fell. */
public final class PvpRespawnTest {
    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(1501);
        var simulation = new SceneRegistry.Instance(9151, 0, map).simulation();
        int start = SceneClock.now();
        var actor = new ActorState(
                219,
                1001,
                "PvP",
                256,
                start,
                map.spawnX(),
                map.spawnY(),
                0,
                0,
                0,
                0,
                start,
                new StarterCatalog.Model("Character/PC/Level", Map.of()),
                false);
        var pads = map.content().entries().stream()
                .filter(e -> Arrays.asList(e.spec().text("tags", "").split(",")).contains("pvp-spawn"))
                .toList();
        try (var member = simulation.join(actor, s -> {})) {
            member.enter();
            var health = (SceneHealth) field(member, "health");
            var movement = (TownMovement) field(member, "movement");
            var invulnerable = SceneHealth.class.getDeclaredField("invulnerableUntil");
            invulnerable.setAccessible(true);
            invulnerable.setInt(health, 0);

            int first = start + 100;
            health.hit(damage(), first);
            member.updateLife(first);
            check(!health.alive() && movement.dead(), "lethal arena damage leaves a corpse");

            int revived = first + SceneHealth.EMERGENCY_REVIVE_DELAY_MILLIS;
            health.advance(revived, SceneHealth.EMERGENCY_REVIVE_DELAY_MILLIS, false);
            check(health.alive(), "the emergency revival answers after five seconds");
            member.updateLife(revived);
            var pad = pads.stream()
                    .filter(p -> Math.abs(movement.x() - p.x()) < .01f && Math.abs(movement.y() - p.y()) < .01f)
                    .findFirst();
            check(pad.isPresent(), "the automatic revival teleports to an authored PvP spawn pad");
            check(!movement.dead(), "the teleported knight stands again");

            int second = revived + 10_000;
            invulnerable.setInt(health, 0);
            check(movement.teleport(0, 0, 0, second), "the knight can move to the arena centre");
            health.hit(damage(), second);
            member.updateLife(second);
            check(health.canSparkRevive(), "a later death needs a Spark");
            check(movement.x() == 0 && movement.y() == 0, "a corpse is never teleported before revival");
            simulation.revive(member, actor.id(), () -> "ok");
            check(
                    movement.x() == 0 && movement.y() == 0,
                    "a paid Spark revival keeps the corpse position instead of a spawn pad");
        }
        System.out.println(
                "PASS: PvP automatic revival lands on one authored spawn pad while a Spark revival stays in place");
    }

    private static Object field(Object target, String name) throws Exception {
        var field = SceneMembership.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static Object damage() {
        return new FireCatalog.DataValue("Damage$Unblockable", Map.of("amount", 1000f, "flags", 1));
    }
}
