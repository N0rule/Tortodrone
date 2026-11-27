package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * Bug 18: Ironclaw's rocket blocks were refused in Phase 4 because the rocket is a native
 * {@code DungeonActorConfig$Bullet} and the engine had no way to move one. The installed client
 * fires it from the trap's own {@code DungeonHandlerConfig$TrapState} action on {@code state = UP},
 * guarded by an unset {@code Tagged} condition whose both branches spawn the same rocket. The
 * importer publishes that graph as the trap's {@code state.2.action} and the scene logic runs it on
 * the state change, so a rocket block that goes up launches its own
 * {@code Bullet/Dynamic Objects/Rocket Block/Rocket Block Rocket}.
 *
 * <p>The floor authors several rocket-block cycles, so this test reads which blocks the scene
 * actually raises instead of assuming every block shares one phase: the traps on cycle
 * {@code DOWN} and the later {@code B} groups stay down and must stay silent.
 */
public final class RocketBlockRocketsTest {
    private static final int SCENE = 320;
    private static final String TRAP = "Dynamic/Traps and Hazards/Rocket Block/Rocket Block";
    private static final String ROCKET = "Bullet/Dynamic Objects/Rocket Block/Rocket Block Rocket";
    /** Native {@code DungeonActorConfig$Bullet} fuse and mask of the rocket. */
    private static final int ROCKET_FUSE = 8000;

    private static final int ROCKET_MASK = 133;
    /** The authored {@code Bullet Speed} argument, which the served bullet follows. */
    private static final float ROCKET_SPEED = 3.5f;
    /** One authored QUICK cycle; the rocket blocks repeat their launch every period. */
    private static final int CYCLE = 4000;

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(SCENE);
        var world = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        var open = new Open();
        var weapons = new SceneWeapons(map.collision());
        weapons.staticCollision(map.staticCollision());
        weapons.targets(open);
        var clock = new int[1];
        var fired = new java.util.LinkedHashMap<Integer, List<FireCatalog.Action>>();
        world.attacks((actor, action) -> {
            fired.computeIfAbsent(actor.id(), key -> new ArrayList<>()).add(action);
            weapons.fire(action, actor, clock[0]);
        });
        var blocks = new ArrayList<Integer>();
        for (var actor : world.actors())
            if (TRAP.equals(world.specification(actor.id()).text("config", ""))) blocks.add(actor.id());
        check(blocks.size() >= 2, "Ironclaw places its rocket blocks: " + blocks.size());
        for (int block : blocks)
            check(
                    !world.specification(block).text("state.2.action", "").isBlank(),
                    "the re-imported rocket block carries its native UP action: " + block);

        // A stamp inside one cycle's up window raises the quick blocks; the authored DOWN and B
        // groups stay where the floor put them.
        clock[0] = (SceneClock.now() / CYCLE + 1) * CYCLE + 2500;
        world.advance(clock[0], List.of());
        var up = blocks.stream().filter(block -> world.entity(block).state == 2).toList();
        check(!up.isEmpty() && up.size() < blocks.size(), "the floor leaves only some blocks up: " + up.size());
        check(!up.isEmpty(), "the quick rocket blocks are up at this phase");
        for (int block : blocks)
            check(
                    (world.entity(block).state == 2) == fired.containsKey(block),
                    "a block runs its UP action exactly when the scene raises it: " + block);
        for (int block : up) check(fired.get(block).size() == 1, "an up block runs its action once");
        for (int block : up) launch(fired.get(block).get(0));
        rockets(weapons, open, up.size());

        // The action belongs to the trap's state, so the block launches again the next time its
        // authored cycle raises it, and stays silent while it is down.
        int block = up.get(0);
        check(fired.get(block).size() == 1, "the first up phase launched one rocket");
        boolean down = false, relaunched = false;
        for (int step = 1; step <= 16 && !relaunched; step++) {
            clock[0] += CYCLE / 4;
            world.advance(clock[0], List.of());
            if (world.entity(block).state != 2) {
                down = true;
                check(fired.get(block).size() == 1, "a down block launches nothing");
            } else if (down) {
                relaunched = true;
                check(fired.get(block).size() == 2, "the next up phase launches the next rocket");
            }
        }
        check(relaunched, "the authored cycle raises the block again after it drops");
        System.out.println("PASS: every raised Ironclaw rocket block launches its native Bullet rocket" + " ("
                + up.size() + " of " + blocks.size() + " blocks)");
    }

    /**
     * The exported UP action: the client's unset {@code Tagged} guard selects the else branch, and
     * both branches are the same native rocket, so the launch is the trap's own bullet config.
     */
    private static void launch(FireCatalog.Action action) {
        check(
                action.kind() == FireCatalog.Kind.CONDITIONAL,
                "the trap's UP action is the authored conditional: " + action.kind());
        check(action.children().size() == 2, "the conditional keeps both authored branches");
        for (var branch : action.children()) {
            check(
                    branch.kind() == FireCatalog.Kind.EMIT_PROJECTILE,
                    "each branch spawns a projectile: " + branch.kind());
            var rocket = branch.actor();
            check(rocket != null, "the branch carries the native bullet payload");
            check("BULLET".equals(rocket.nativeType()), "the rocket is a native Bullet: " + rocket.nativeType());
            check(
                    ROCKET.equals(rocket.config().name()),
                    "the rocket keeps its config: " + rocket.config().name());
            check(rocket.fuse() == ROCKET_FUSE, "the rocket keeps the native 8000 ms fuse: " + rocket.fuse());
            check(
                    Math.abs(rocket.speed() - ROCKET_SPEED) < 1e-6f,
                    "the rocket keeps its authored speed: " + rocket.speed());
            check(rocket.collisionMask() == ROCKET_MASK, "the rocket keeps its native collision mask");
            check(rocket.detonation() != null, "the rocket carries the native hazard detonation");
        }
    }

    /** The served wire state of the launched rockets: native kind, config and speed, in flight. */
    private static void rockets(SceneWeapons weapons, Open open, int up) {
        var rockets = new ArrayList<ActorState>();
        for (var actor : weapons.actors())
            if (actor.projectile() != null && actor.projectile().config().name().equals(ROCKET)) rockets.add(actor);
        check(rockets.size() == up, "every up block publishes its rocket: " + rockets.size());
        long walled = rockets.stream()
                .filter(rocket -> rocket.projectile().destroyed() != Integer.MAX_VALUE)
                .count();
        check(
                walled == open.detonated.size(),
                "a rocket the block walls in detonates at its muzzle instead of flying: " + walled);
        for (var rocket : rockets) {
            check("BULLET".equals(rocket.projectile().nativeType()), "the rocket is the native Bullet actor");
            check(
                    Math.abs(rocket.projectile().speed() - ROCKET_SPEED) < 1e-6f,
                    "the rocket follows its authored Bullet Speed: "
                            + rocket.projectile().speed());
            check((rocket.flags() & 2) != 0, "the rocket flies instead of resting");
        }
    }

    /**
     * The floor is open where the rockets fly, so the only detonation this test can see is the
     * engine's muzzle rule: a rocket that starts inside a collidable detonates on the spot instead
     * of flying through the wall.
     */
    private static final class Open implements SceneWeapons.Targets {
        private final List<Float> detonated = new ArrayList<>();

        @Override
        public boolean contact(float x, float y, int owner) {
            return false;
        }

        @Override
        public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
            detonated.add(x);
        }
    }
}
