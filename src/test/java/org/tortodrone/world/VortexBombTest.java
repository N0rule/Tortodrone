package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneCombatEvent;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneDamage;

/** Real exported vortex chains, including range, immunity, timing and final damage. */
public final class VortexBombTest {
    public static void main(String[] args) throws Exception {
        var catalog = FireCatalog.load(org.tortodrone.support.ContentFixture.path("combat/fires.json"));
        for (String name : List.of("Graviton Vortex", "Electron Vortex", "Celestial Vortex"))
            verify(catalog, "Weapon/Bomb/" + name);
        verifyActiveChase(catalog);
        System.out.println(
                "PASS: all three vortex bombs pull nearby monsters through five timed stages, respect range/masks/impulse immunity, damage once at the end and terminate; a chasing monster is held inside the suction");
    }

    private static ActorState player(float x) {
        return new ActorState(
                219,
                1001,
                "Fixture",
                0,
                100,
                x,
                0,
                0,
                0,
                0,
                KnightCombat.CHARGED,
                100,
                new StarterCatalog.Model("Fixture", Map.of()));
    }

    private static SceneContent.Spec monster(int mask, int level) {
        return new SceneContent.Spec(Map.of(
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Monster",
                "config",
                "Fixture",
                "health",
                "10000",
                "damage-mask",
                Integer.toString(mask),
                "impulse-level",
                Integer.toString(level),
                "radius",
                ".2",
                "collision-flags",
                "8"));
    }

    private static void verify(FireCatalog catalog, String name) throws Exception {
        var terrain = SceneWeaponsTest.openTerrain();
        var content = new SceneContent(
                List.of(
                        new SceneContent.Entry("near", 1.7f, 0, 0, monster(2, 1)),
                        new SceneContent.Entry("outside", 3.5f, 0, 0, monster(2, 1)),
                        new SceneContent.Entry("mask", 0, 1.7f, 0, monster(1, 1)),
                        new SceneContent.Entry("immune", 0, -1.7f, 0, monster(2, 9))),
                Map.of());
        var world = new SceneEntities(content, terrain);
        var originals = world.actors();
        var feedback = new ArrayList<SceneCombatEvent>();
        world.feedback(feedback::add);
        var impulses = new ArrayList<Integer>();
        var damage = new ArrayList<Integer>();
        var scene = new SceneWeapons(terrain);
        scene.catalog(catalog);
        scene.targets(new SceneWeapons.Targets() {
            public boolean contact(float x, float y, int owner) {
                return false;
            }

            public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
                throw new AssertionError("Missing projectile source shape");
            }

            public void damage(
                    StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Object shape) {
                damage.add(stamp);
                world.damage(region, x, y, rotation, stamp, owner, shape);
            }

            public void impulse(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
                check(
                        Math.abs(SceneDamage.number(region.arguments().get("shape"), "radius", 0) - 1.95f) < .001f,
                        name + " retains its native pull radius");
                impulses.add(stamp);
                world.impulse(region, x, y, rotation, stamp, owner);
            }
        });
        var player = player(0);
        int[] playerImpulses = {0};
        world.playerImpulse((id, impulse) -> playerImpulses[0]++);
        scene.attack(player.id(), new KnightCombat.AttackStart(name, KnightCombat.CHARGED, 100, 0, 400));
        for (int stamp = 101; stamp <= 6001; stamp += 25) {
            world.advance(stamp, List.of(player));
            scene.advance(stamp, List.of(player));
            if (stamp == 2576)
                check(world.actor(originals.getFirst().id()).x() == 1.7f, name + " waits for the first implode fuse");
            if (stamp == 2801)
                check(
                        world.actor(originals.getFirst().id()).x() < 1,
                        name + " pulls a target well outside the old fallback area");
        }
        check(
                impulses.equals(List.of(2600, 3100, 3600, 4100, 4600)),
                name + " executes exactly five half-second pull stages");
        check(damage.equals(List.of(2100, 5100)), name + " preserves opening/final damage timing");
        check(
                feedback.stream()
                                .filter(e -> e.actor() == originals.getFirst().id()
                                        && e.timestamp() == 5100
                                        && e.amount() > 0)
                                .count()
                        == 1,
                name + " final explosion damages the pulled target once");
        check(
                feedback.stream().noneMatch(e -> e.actor() == originals.get(1).id()),
                name + " does not damage the distant target");
        for (int i = 1; i < originals.size(); i++) {
            var before = originals.get(i);
            var after = world.actor(before.id());
            check(
                    before.x() == after.x() && before.y() == after.y(),
                    name + " respects range, damage mask and impulse immunity");
        }
        check(playerImpulses[0] == 0, name + " monster pull does not affect its owner");
        check(scene.actors().isEmpty(), name + " removes all vortex carrier actors");
        scene.advance(20000, List.of(player));
        check(impulses.size() == 5 && damage.size() == 2, name + " chain does not repeat");
    }

    /** A live-server monster chases the knight who planted the bomb. Each implosion impulse
     *  carries it while active, so its own pursuit yields and it stays inside the suction
     *  until the final explosion scatters it away. */
    private static void verifyActiveChase(FireCatalog catalog) throws Exception {
        var fields = new HashMap<String, String>();
        fields.putAll(Map.of(
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Monster",
                "config",
                "Fixture",
                "health",
                "10000",
                "damage-mask",
                "2",
                "impulse-level",
                "1",
                "radius",
                ".2",
                "collision-flags",
                "8"));
        fields.putAll(Map.of(
                "speed", "4",
                "turn-rate", "100",
                "acquire-distance", "40",
                "acquisition-interval", "0",
                "attack-distance", "0",
                "attack", "0"));
        fields.putAll(Map.of(
                "attack.0.land", "0",
                "attack.0.clear", "100",
                "attack.0.fire-speed", "1",
                "attack.0.fires", ""));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("chaser", 1.7f, 0, 0, new SceneContent.Spec(fields))), Map.of());
        var world = new SceneEntities(content, SceneWeaponsTest.openTerrain());
        int id = world.actors().getFirst().id();
        var feedback = new ArrayList<SceneCombatEvent>();
        world.feedback(feedback::add);
        var scene = new SceneWeapons(world.terrain());
        scene.catalog(catalog);
        scene.targets(new SceneWeapons.Targets() {
            public boolean contact(float x, float y, int owner) {
                return false;
            }

            public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
                throw new AssertionError("Missing projectile source shape");
            }

            public void damage(
                    StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Object shape) {
                world.damage(region, x, y, rotation, stamp, owner, shape);
            }

            public void impulse(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
                world.impulse(region, x, y, rotation, stamp, owner);
            }
        });
        var planted = player(0);
        scene.attack(
                planted.id(),
                new KnightCombat.AttackStart("Weapon/Bomb/Graviton Vortex", KnightCombat.CHARGED, 100, 0, 400));
        float furthest = 0;
        for (int stamp = 101; stamp <= 6001; stamp += 25) {
            // The knight plants the bomb at the origin and then runs away from the chaser.
            float x = stamp < 1100 ? 0 : Math.min(8, (stamp - 1100) / 1000f);
            var running = player(x);
            world.advance(stamp, List.of(running));
            scene.advance(stamp, List.of(running));
            var chaser = world.actor(id);
            if (stamp == 2501)
                check(
                        Math.hypot(chaser.x(), chaser.y()) > .6,
                        "an active monster walks up to the planted bomb before the implosion");
            if (stamp >= 2600 && stamp <= 5100)
                furthest = Math.max(furthest, (float) Math.hypot(chaser.x(), chaser.y()));
        }
        check(furthest <= 1.5f, "a chasing monster stays inside the suction for the whole vortex");
        check(
                feedback.stream()
                                .filter(e -> e.actor() == id && e.timestamp() == 5100 && e.amount() > 0)
                                .count()
                        == 1,
                "the final explosion damages the monster held in the vortex");
        var scattered = world.actor(id);
        check(
                Math.hypot(scattered.x(), scattered.y()) > 4,
                "the final explosion scatters the captured monster away from the bomb");
    }
}
