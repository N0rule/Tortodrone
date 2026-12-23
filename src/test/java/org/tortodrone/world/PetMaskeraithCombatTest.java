package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.support.ContentFixture;

/** Maskeraith against the prepared native graphs: Caustic Quills' captured burst cadence and
 *  Hexing Haze's expiry damage. Both fixes come from the 2026-12-22 client capture. */
public final class PetMaskeraithCombatTest {
    private static final StarterCatalog.Model MODEL = new StarterCatalog.Model("Fixture", Map.of());

    public static void main(String[] args) throws Exception {
        var fires = FireCatalog.load(ContentFixture.path("town/pet-fires.json"));
        // Retail capture: five quills exactly 100 ms apart at power 0
        // (927949..928349), eleven for Ultimate B (845417..846421, 979039..980081).
        quills(fires, "Sprite/Maskeraith/Caustic Quills|0|0|NORMAL", 5);
        quills(fires, "Sprite/Maskeraith/Caustic Quills, Ultimate B|0|0|NORMAL", 11);
        hexingHaze(fires);
    }

    private static void quills(FireCatalog fires, String key, int expected) throws Exception {
        var attack = fires.find(key, KnightCombat.NORMAL);
        check(attack != null && attack.fireRefs().size() == 1, key + " has one prepared fire ref");
        var spawn = attack.fireRefs().getFirst().action();
        check(
                spawn.kind() == FireCatalog.Kind.EMIT_PROJECTILE && spawn.actor() != null,
                key + " spawns the native quill spawner");
        var timer = spawn.actor().timers().getFirst();
        check(
                timer.delay() == 100 && timer.interval() == 100 && timer.limit() == expected,
                key + " emits " + expected + " quills every 100 ms");
        String bullet = timer.action().actor().config().name();
        var weapons = new SceneWeapons(SceneWeaponsTest.openTerrain());
        weapons.catalog(fires);
        int stamp = 1000;
        var owner = new ActorState(210, 0, "Maskeraith", 0, stamp, 0, 0, 0, 0, 0, KnightCombat.NORMAL, stamp, MODEL);
        check(weapons.fire(spawn, owner, stamp), key + " fires");
        weapons.advance(stamp + 100 * expected, List.of(owner));
        var shots = weapons.actors().stream()
                .filter(actor -> actor.config().name().equals(bullet))
                .toList();
        check(shots.size() == expected, key + " released " + expected + " quills, got " + shots.size());
        for (int i = 0; i < shots.size(); i++)
            check(shots.get(i).created() == stamp + 100 * (i + 1), key + " quill " + i + " left at its 100 ms slot");
        for (int i = 1; i < shots.size(); i++)
            check(shots.get(i).created() - shots.get(i - 1).created() == 100, key + " keeps a 100 ms cadence");
    }

    private static void hexingHaze(FireCatalog fires) throws Exception {
        var prepared = SceneCatalog.load(ContentFixture.path("maps")).scene(294).content();
        var monster = new SceneContent.Spec(Map.of(
                "native-type",
                "Monster",
                "config",
                "Monster/Fixture",
                "health",
                "10000",
                "radius",
                ".2",
                "damage-mask",
                "2",
                "collision-flags",
                "8",
                "impulse-level",
                "9"));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("target", .5f, 0, 0, monster)),
                prepared.scales(),
                Map.of(),
                prepared.stats(),
                prepared.items(),
                Map.of(),
                prepared.statuses());
        var terrain = SceneWeaponsTest.openTerrain();
        var world = new SceneEntities(content, terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.catalog(fires);
        weapons.targets(world);
        int[] clock = {0};
        world.attacks((actor, action) -> weapons.fire(action, actor, clock[0]));
        int stamp = SceneClock.now() + 10;
        var player = owner(stamp, KnightCombat.NORMAL);
        var players = List.of(player);
        world.advance(stamp, players);
        int target = world.actors().getFirst().id();
        float before = world.actor(target).entity().health();
        var attack = fires.find("Sprite/Maskeraith/Hexing Haze|0|0|NORMAL", KnightCombat.NORMAL);
        check(attack != null, "base Hexing Haze is prepared");
        clock[0] = stamp;
        // The native graph ends in FAIL so the cast has no continuation; the region action still ran.
        weapons.fire(attack.fireRefs().getFirst().action(), player, stamp);
        check(has(content, world.actor(target), "Expires"), "Hexing Haze applies its expiry status");
        check(world.actor(target).entity().health() == before, "the Haze cast itself deals no damage");
        int expires = world.actor(target).entity().status().expires().getFirst();
        clock[0] = expires + 1;
        world.advance(expires + 1, players);
        float expected = (float) Math.ceil(content.scales().get("PC/Damage/Bomb/Bomb Base"));
        float dealt = Math.round((before - world.actor(target).entity().health()) * 10000);
        check(dealt == expected, "Haze expiry deals the native " + expected + " damage, got " + dealt);
        check(!has(content, world.actor(target), "Expires"), "the Haze status clears at expiry");
    }

    private static ActorState owner(int stamp, int activity) {
        return new ActorState(219, 1001, "Fixture", 0, stamp, 0, 0, 0, 0, 0, activity, stamp, MODEL);
    }

    private static boolean has(SceneContent prepared, ActorState actor, String kind) {
        return actor.entity().status().conditions().stream().anyMatch(ref -> {
            var spec = prepared.statuses().get(ref.name());
            return spec != null && spec.text("class", "").equals(kind);
        });
    }
}
