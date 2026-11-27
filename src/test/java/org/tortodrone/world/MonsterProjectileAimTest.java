package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.List;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;

/**
 * The stock client strips {@code SpawnRotatedActor.relative} for inlined monster attack
 * graphs, so a Scuttlebot's bullet carried the absolute default heading and flew to the
 * right of the map. A source-located spawn with the stripped default aims along the
 * attacker's facing; an authored absolute heading still keeps its world angle.
 */
public final class MonsterProjectileAimTest {
    private MonsterProjectileAimTest() {}

    public static void main(String[] args) throws Exception {
        for (float facing : new float[] {0, (float) (Math.PI / 2), (float) Math.PI, (float) -Math.PI / 2}) {
            var weapons = new SceneWeapons(SceneWeaponsTest.openTerrain());
            var source = monster(facing);
            check(weapons.fire(stripped(0), source, 1000), "a stripped source-located projectile spawns a bullet");
            var shot = weapons.actors().getFirst();
            check(
                    Math.abs(Math.IEEEremainder(shot.rotation() - facing, 2 * Math.PI)) < 1e-3,
                    "a stripped source spawn is aimed along the attacker's facing " + facing);
            weapons.advance(1100, List.of());
            var moved = weapons.actors().getFirst();
            check(
                    Math.cos(facing) * moved.x() + Math.sin(facing) * moved.y() > 0,
                    "and the bullet travels that way instead of to the right");
        }
        var absolute = new SceneWeapons(SceneWeaponsTest.openTerrain());
        check(absolute.fire(stripped((float) Math.PI / 4), monster(0), 1000), "an authored absolute spawn still fires");
        check(
                Math.abs(absolute.actors().getFirst().rotation() - Math.PI / 4) < 1e-3,
                "an authored absolute heading keeps its world angle");
        System.out.println(
                "PASS: stripped monster projectile spawns aim along the attacker; authored absolute headings stay absolute");
    }

    /** A Scuttlebot-shaped attack: three source bullets and the melee region after them. */
    private static FireCatalog.Action stripped(float rotation) {
        var bullet = new FireCatalog.ActorSpec(
                "BULLET",
                new StarterCatalog.Model("Bullet/Monster/Scuttlebot Bullet", java.util.Map.of()),
                400,
                4,
                0,
                0,
                0,
                0,
                0,
                null,
                null,
                0,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                false);
        return new FireCatalog.Action(
                FireCatalog.Kind.EMIT_PROJECTILE,
                null,
                bullet,
                "Source",
                "",
                "",
                0,
                0,
                rotation,
                0,
                false,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                "",
                "",
                List.of());
    }

    private static ActorState monster(float rotation) {
        return new ActorState(
                500,
                0,
                "Scuttlebot",
                0,
                1000,
                0,
                0,
                rotation,
                rotation,
                0,
                0,
                0,
                new StarterCatalog.Model("Fixture", java.util.Map.of()),
                false);
    }
}
