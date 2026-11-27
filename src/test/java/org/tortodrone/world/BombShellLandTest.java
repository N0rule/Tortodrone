package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.ProjectileState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneDamage;
import org.tortodrone.resources.ContentManager;

/**
 * Bug 5: a thrown Bomb Shell has to detonate. The installed client authors the shell as a
 * {@code DungeonLift} whose single handler is a {@code HandlerConfig$SignalStart} spawning the
 * {@code Dynamic/Lift Objects/Parts/Bomb Shell (Bullet)} actor; Ancient Generator places it from a
 * respawn pad, so the whole lift comes out of the served map, not out of this test.
 *
 * <p>Nothing here is invented: the shell's flight fields are the map's own {@code child.*}
 * overrides of the native config (throwable, speed 5, throw time 1 ms, fall speed 10, fuse 1500),
 * the land action is the exported handler graph, and the bullet's 750 ms fuse, speed 12, collision
 * mask 141 and its detonation (the client-evaluated Bomb Base +10 damage at depth zero and a
 * level 2 impulse of 4 units over 500 ms) are the client's values for that config.
 */
public final class BombShellLandTest {
    private static final int SCENE = 337;
    private static final String SHELL = "Dynamic/Lift Objects/Bomb Shell";
    private static final String BULLET = "Dynamic/Lift Objects/Parts/Bomb Shell (Bullet)";
    private static final int BULLET_FUSE = 750;

    private static final float BULLET_SPEED = 12f;
    /** The client-evaluated {@code PC/Damage/Bomb/Bomb Base +10} amount at depth zero. */
    private static final float BOMB_DAMAGE = 24.724998f;

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(SCENE);
        var world = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        var hits = new Recorder(world);
        var weapons = new SceneWeapons(map.collision());
        weapons.staticCollision(map.staticCollision());
        weapons.targets(hits);
        var clock = new int[1];
        var fired = new ArrayList<FireCatalog.Action>();
        world.attacks((actor, action) -> {
            fired.add(action);
            weapons.fire(action, actor, clock[0]);
        });

        int shell = shell(world);
        var spec = world.specification(shell);
        check(spec.flag("can-throw", true), "the native Bomb Shell can be thrown like a pot");
        check(spec.integer("fuse", -1) == 1500, "the shell keeps its native 1500 ms fuse");
        check(spec.integer("throw-time", -1) == 1, "the shell keeps its native throw time");
        check(Math.abs(spec.number("fall-speed", -1) - 10) < 1e-6f, "the shell keeps its native fall speed");
        check(Math.abs(spec.number("speed", -1) - 5) < 1e-6f, "the shell keeps its native flight speed");
        check(!spec.text("land-action", "").isBlank(), "the imported shell carries the native land action");

        int stamp = SceneClock.now();
        var start = world.actor(shell);
        startX = start.x();
        var player = knight(start.x(), start.y(), stamp);
        clock[0] = stamp;
        world.advance(stamp, List.of(player));
        check(world.carry(shell, player, stamp + 1), "a knight picks the placed shell up");
        world.throwLift(shell, player, stamp + 2);
        check(fired.isEmpty(), "throwing the shell does not detonate it in the hand");
        // The throw time is 1 ms and the shell falls ten units a second from one unit up, so a
        // 200 ms tick lands it on the floor instead of leaving it in the air.
        clock[0] = stamp + 202;
        world.advance(clock[0], List.of(player));
        check(fired.size() == 1, "landing the shell runs its native land action once: " + fired.size());
        var spawn = fire(fired.get(0));
        check(
                spawn.kind() == FireCatalog.Kind.EMIT_PROJECTILE,
                "the native land action spawns the bullet actor: " + spawn.kind());
        check("Source".equals(spawn.targetType()), "the part spawns at the landed shell");
        var bullet = spawn.actor();
        check(bullet != null, "the land action carries the native bullet payload");
        check("BULLET".equals(bullet.nativeType()), "the part is a native Bullet: " + bullet.nativeType());
        check(
                BULLET.equals(bullet.config().name()),
                "the part keeps its config: " + bullet.config().name());
        check(bullet.fuse() == BULLET_FUSE, "the bullet keeps the native 750 ms fuse: " + bullet.fuse());
        check(
                Math.abs(bullet.speed() - BULLET_SPEED) < 1e-6f,
                "the bullet keeps the native speed 12: " + bullet.speed());
        check(bullet.collisionMask() == 141, "the bullet keeps its native collision mask: " + bullet.collisionMask());
        detonation(bullet);
        published(weapons);
        // The bullet leaves the shell and detonates where the fixture's wall stops it.
        for (int step = 1; step <= 10 && hits.damage.isEmpty(); step++) {
            clock[0] = stamp + 202 + step * 20;
            weapons.advance(clock[0], List.of(player));
        }
        check(hits.damage.size() == 1, "the flying bullet detonates on impact: " + hits.damage.size());
        check(hits.amounts.contains(BOMB_DAMAGE), "the detonation applies the native Bomb damage: " + hits.amounts);
        System.out.println(
                "PASS: a thrown Bomb Shell lands, spawns its native Bullet part and detonates with its native damage and impulse");
    }

    /** The native handler wraps the spawn in a compound, exactly as the client authors it. */
    private static FireCatalog.Action fire(FireCatalog.Action action) {
        FireCatalog.Action current = action;
        while (current.kind() == FireCatalog.Kind.COMPOUND) {
            check(current.children().size() == 1, "the native land action is a single spawn");
            current = current.children().get(0);
        }
        return current;
    }

    /** The served wire state of the spawned part. */
    private static float startX = Float.NaN;

    private static void published(SceneWeapons weapons) {
        var live = weapons.actors().stream()
                .filter(a -> a.projectile() != null)
                .filter(a -> a.projectile().nativeType().equals("BULLET"))
                .toList();
        check(live.size() == 1, "the landed shell publishes one live bullet: " + live.size());
        ProjectileState bullet = live.get(0).projectile();
        check(BULLET.equals(bullet.config().name()), "the published bullet is the Bomb Shell part");
        check(Math.abs(bullet.speed() - BULLET_SPEED) < 1e-6f, "the published bullet carries speed 12");
        check(live.get(0).x() != startX, "the published bullet has already left the shell");
    }

    /** The bullet's detonation is the native {@code DamageRegionFromPoint} of the Bomb Shell. */
    private static void detonation(FireCatalog.ActorSpec bullet) {
        var detonation = bullet.detonation();
        check(detonation != null, "the bullet carries its native detonation");
        FireCatalog.Action region = detonation;
        while (region.kind() == FireCatalog.Kind.COMPOUND && !region.children().isEmpty())
            region = region.children().get(0);
        check(
                region.kind() == FireCatalog.Kind.DAMAGE_REGION,
                "the detonation damages a region on impact: " + region.kind());
        check(region.config() != null, "the region is the client's authored config");
        Object damage = region.config().arguments().get("damage");
        var amounts = new ArrayList<Float>();
        collect(damage, amounts);
        check(amounts.contains(BOMB_DAMAGE), "the detonation keeps the client's Bomb damage: " + amounts);
        check(
                damage instanceof FireCatalog.DataValue value && value.type().endsWith("$Normal"),
                "the depth-scaled Bomb damage is already evaluated to a normal hit: " + damage);
        check(Math.abs(SceneDamage.number(damage, "flags", -1) - 2) < 1e-6f, "the Bomb hit reacts with flags 2");
        Object impulse = region.config().arguments().get("impulse");
        check(Math.abs(SceneDamage.number(impulse, "level", -1) - 2) < 1e-6f, "the detonation keeps impulse level 2");
        check(
                Math.abs(SceneDamage.number(SceneDamage.field(impulse, "translation"), "x", 0) - 4) < 1e-6f,
                "the detonation keeps the native 4-unit impulse translation");
        check(SceneDamage.number(impulse, "duration", 0) == 500, "the detonation keeps the 500 ms impulse");
    }

    /** Walk a damage config to the amounts the client evaluated for it. */
    private static void collect(Object damage, List<Float> amounts) {
        if (damage instanceof FireCatalog.DataValue value) {
            for (var field : value.fields()) {
                if (field.name().equals("amount") && field.value() instanceof Number number)
                    amounts.add(number.floatValue());
                collect(field.value(), amounts);
            }
        } else if (damage instanceof FireCatalog.ListValue list) {
            for (Object child : list.values()) collect(child, amounts);
        }
    }

    /**
     * Records what the projectile set asks of the scene and stops every bullet half a unit past
     * its launch point, standing in for the wall a real floor would supply.
     */
    private static final class Recorder implements SceneWeapons.Targets {
        private final SceneEntities world;
        private final List<String> damage = new ArrayList<>();
        private final List<Float> amounts = new ArrayList<>();
        private float stopX = Float.NaN;

        Recorder(SceneEntities world) {
            this.world = world;
        }

        @Override
        public boolean contact(float x, float y, int owner) {
            if (Float.isNaN(stopX)) stopX = x + .5f;
            return x >= stopX;
        }

        @Override
        public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
            throw new AssertionError("believed projectile missing its shape");
        }

        @Override
        public void damage(
                StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Object shape) {
            damage.add(region.name());
            var found = new ArrayList<Float>();
            collect(region.arguments().get("damage"), found);
            amounts.addAll(found);
            world.damage(region, x, y, rotation, stamp, owner, shape);
        }

        @Override
        public void impulse(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
            world.impulse(region, x, y, rotation, stamp, owner);
        }

        @Override
        public ActorState actor(int id) {
            return world.actor(id);
        }
    }

    /** The shell Ancient Generator's respawn pad places in the served scene. */
    private static int shell(SceneEntities world) {
        for (var actor : world.actors()) {
            var spec = world.specification(actor.id());
            if (spec != null && SHELL.equals(spec.text("config", ""))) return actor.id();
        }
        throw new IllegalStateException("the served Ancient Generator places no " + SHELL);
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
