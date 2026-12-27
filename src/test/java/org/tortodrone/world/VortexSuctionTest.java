package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/**
 * Stock Graviton Vortex suction. The client authors the charged bomb as a
 * {@code Bomb/Gravidos (Charged)} whose detonation chains five
 * {@code Bomb/Parts/Gravidos (Implode) (Charged)} bombs, each an
 * {@code ImpartImpulse} with {@code ImpulseConfig$DamageImpulse} translation
 * {@code -1.25,-0.25}. The bomb is planted at the caster, so a knight standing on it
 * must not stall the pulled monster at body range: native impulse integration only
 * reflects off terrain, not other bodies.
 */
public final class VortexSuctionTest {
    private static final String VORTEX = "Weapon/Bomb/Graviton Vortex";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(1500);
        var dummySpec = new SceneContent.Spec(java.util.Map.of(
                "native-type",
                "Monster",
                "config",
                "Monster/Fixture",
                "health",
                "50000",
                "radius",
                "1.5",
                "damage-mask",
                "3",
                "collision-flags",
                "8",
                "collision-mask",
                "79"));
        var content = map.content().withEntries(List.of(new SceneContent.Entry("vortex_dummy", 0, 7, 0, dummySpec)));
        var world = new SceneEntities(content, map.collision());
        var weapons = new SceneWeapons(map.collision());
        weapons.staticCollision(map.staticCollision());
        weapons.targets(new Targets(world));

        var dummy = world.entityValues().stream()
                .filter(e -> e.kind.equals("Monster") && e.spec.integer("health", 0) == 50_000)
                .findFirst()
                .orElseThrow();
        check(dummy.spec.integer("damage-mask", 0) == 3, "the synthetic dummy accepts the vortex flags");

        var fires = FireCatalog.load(Path.of(".").resolve("content/_internal/fires.json.gz"));
        var entry = fires.find(VORTEX, KnightCombat.CHARGED);
        check(entry != null && entry.fireRefs().size() == 1, "the client exports the vortex charged graph");
        var action = entry.fireRefs().getFirst().action();
        check(impulses(action) >= 5, "the authored vortex chains five implode impulses: " + impulses(action));

        int stamp = SceneClock.now() + 1000;
        float bombX = dummy.x, bombY = dummy.y - 2f;
        var knight = new ActorState(
                219,
                1001,
                "Knight",
                0,
                stamp,
                bombX,
                bombY,
                0,
                0,
                0,
                0,
                stamp,
                new StarterCatalog.Model("Character/PC/Level", java.util.Map.of()),
                false);
        float health = dummy.health;
        check(weapons.fire(action, knight, stamp), "the charged vortex bomb is authored and fires");

        // Six seconds covers the 2000 ms bomb fuse plus the five 500 ms implode chain and
        // the final explode graph, while keeping the knight standing on the vortex center.
        float closest = Float.MAX_VALUE;
        for (int i = 1; i <= 130; i++) {
            int now = stamp + i * 50;
            world.advance(now, List.of(knight));
            weapons.advance(now, List.of(knight));
            closest = Math.min(closest, (float) Math.hypot(dummy.x - bombX, dummy.y - bombY));
        }

        check(dummy.health < health, "the authored vortex blast damaged the dummy");
        check(
                closest < 1f,
                "the vortex suction carries the dummy to the bomb center through the knight (closest "
                        + String.format(Locale.ROOT, "%.3f", closest) + " from 2.000)");
        System.out.println("PASS: stock Graviton Vortex implode chain pulls a monster into the planted bomb");
    }

    /** The authored implode impulses only; the two blast regions carry their own damage impulse. */
    private static int impulses(FireCatalog.Action action) {
        int count = action.kind() == FireCatalog.Kind.IMPULSE_REGION ? 1 : 0;
        for (var child : action.children()) count += impulses(child);
        if (action.actor() != null && action.actor().detonation() != null)
            count += impulses(action.actor().detonation());
        return count;
    }

    private static final class Targets implements SceneWeapons.Targets {
        private final SceneEntities world;

        Targets(SceneEntities world) {
            this.world = world;
        }

        public boolean contact(float x, float y, int owner) {
            return false;
        }

        public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
            world.damage(region, x, y, rotation, stamp, owner);
        }

        public void damage(
                StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Object shape) {
            world.damage(region, x, y, rotation, stamp, owner, shape);
        }

        public void impulse(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
            world.impulse(region, x, y, rotation, stamp, owner);
        }

        public ActorState actor(int id) {
            return world.actor(id);
        }
    }
}
