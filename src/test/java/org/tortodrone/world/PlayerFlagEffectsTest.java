package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import org.tortodrone.core.character.ClientFlags;
import org.tortodrone.core.character.OccupantBadge;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.MapScene;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.core.world.WeaponCatalog;
import org.tortodrone.resources.SceneCatalog;

/** Stock player toggles are enforced by the scene, not only published to the client. */
public final class PlayerFlagEffectsTest {
    private static final int BASE_HEALTH = 200;

    public static void main(String[] args) throws Exception {
        var catalog = SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps"));
        var map = catalog.scene(294);
        var content = new SceneContent(
                List.of(),
                map.content().scales(),
                Map.of(),
                Map.of("player.base-health", (float) BASE_HEALTH),
                map.content().items(),
                Map.of(),
                map.content().statuses());
        var isolated = new MapScene(
                map.id(),
                map.zone(),
                map.zoneName(),
                map.name(),
                map.image(),
                "training",
                map.version(),
                5.5f,
                -12.5f,
                0,
                1,
                map.collision(),
                map.layout(),
                ScenePortals.EMPTY,
                content);
        var simulation = new SceneRegistry.Instance(791, 1, isolated).simulation();
        var entitiesField = SceneSimulation.class.getDeclaredField("entities");
        entitiesField.setAccessible(true);
        var entities = (SceneEntities) entitiesField.get(simulation);
        var publications = new LinkedBlockingQueue<SceneSnapshot>();
        int stamp = SceneClock.now();
        var model = new StarterCatalog.Model("Character/PC/Default", Map.of());
        var member = simulation.join(
                new ActorState(219, 1001, "Fixture", 256, stamp, 5.5f, -12.5f, 0, 0, 0, 0, stamp, model, false),
                publications::add);
        member.combat(WeaponCatalog.empty(), new WorldProfile(219, 1, 1, 0, 0, 1, List.of()));
        member.playerFlags(
                ClientFlags.INVINCIBLE | ClientFlags.INVISIBLE | ClientFlags.UNCOLLIDABLE | ClientFlags.FAST,
                OccupantBadge.GAME_MASTER);
        member.enter();
        // A loaded client ends the native loading pose with its first input frame.
        int loaded = SceneClock.now();
        check(
                member.input(loaded, 0, 0, 0, loaded, loaded, System.nanoTime() / 1_000_000L),
                "fixture client finishes loading");
        // This fixture tests the toggle flags, outside the native entry protection window.
        var healthField = SceneMembership.class.getDeclaredField("health");
        healthField.setAccessible(true);
        var immunity = SceneHealth.class.getDeclaredField("invulnerableUntil");
        immunity.setAccessible(true);
        immunity.setInt(healthField.get(member), 0);
        await(publications, snapshot -> true);
        int actor = member.appearance.id();

        var flags = simulation.snapshot().players().getFirst().flags();
        check(
                (flags & 8) != 0
                        && (flags & 16) != 0
                        && (flags & 32) != 0
                        && (flags & SceneHealth.INVULNERABLE_FLAG) != 0,
                "invisible, uncollidable, fast and invincible publish their native pawn flags");
        check(!entities.targetablePlayer(actor), "an invisible knight is not a monster target candidate");
        check(
                simulation.snapshot().players().getFirst().badge() == OccupantBadge.GAME_MASTER,
                "the occupant badge follows the game-master flag instead of the account role");

        int before = SceneClock.now();
        hit(entities);
        awaitTime(publications, before + 50);
        check(member.health().current() == BASE_HEALTH, "an invincible knight refuses the hit without losing health");

        member.playerFlags(0, OccupantBadge.OOO);
        awaitTime(publications, before + 100);
        check(
                simulation.snapshot().players().getFirst().badge() == OccupantBadge.OOO,
                "clearing the flag republishes the OOO badge for a staff session");
        check(entities.targetablePlayer(actor), "clearing invisible restores targetability");
        before = SceneClock.now();
        hit(entities);
        awaitTime(publications, before + 50);
        check(member.health().current() == BASE_HEALTH - 20, "clearing invincible lets the same hit land");
        check(
                (simulation.snapshot().players().getFirst().flags() & SceneHealth.INVULNERABLE_FLAG) == 0,
                "the invulnerable pawn flag clears with the toggle");
        member.close();
        System.out.println(
                "PASS: stock player flags publish native pawn bits, hide the knight from targeting and refuse damage until cleared");
    }

    private static void hit(SceneEntities entities) {
        int stamp = SceneClock.now();
        entities.damage(new StarterCatalog.Model("DamageRegion", Map.of("damage", damage)), 5.5f, -12.5f, 0, stamp, 0);
    }

    private static final Object damage = new FireCatalog.DataValue(
            "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
            Map.of("flags", 1, "amount", (float) 20, "shouldReact", false));

    private static void awaitTime(BlockingQueue<SceneSnapshot> publications, int time) throws Exception {
        await(publications, snapshot -> snapshot.timestamp() >= time);
    }

    private static void await(BlockingQueue<SceneSnapshot> publications, Predicate<SceneSnapshot> ready)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            var snapshot = publications.poll(100, TimeUnit.MILLISECONDS);
            if (snapshot != null && ready.test(snapshot)) return;
        }
        throw new AssertionError("Missing player flag publication");
    }
}
