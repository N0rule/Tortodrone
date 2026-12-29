package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/**
 * Ancient Generator regressions: the green training prize box breaks, a placed floor crown can
 * be collected, the Battlepod hatch runs its authored state action to spawn the boss, Retrodes
 * enter their emerge activity on spawn, and the restored pod-loot/monitor handlers stay exported.
 */
public final class AncientGeneratorFixesTest {
    private static final int SCENE = 337;
    private static final String TRAINING_BOX = "Block/Treasure, Training";
    private static final String CROWN = "Item/Consumable/Crowns/Copper Crown";
    private static final String HATCH = "Character/NPC/Monster/Construct/Blastcore/Parts/Hatch Activator";
    private static final String BATTLEPOD = "Character/NPC/Monster/Construct/Blastcore/Presets/BP Training Grounds";
    private static final String RETRODE = "Character/NPC/Monster/Construct/Retrode/Retrode (TG)";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(SCENE);
        greenPrizeBoxBreaks(map);
        placedFloorCrownCollects(map);
        hatchSpawnsBattlepodAndRetrodesEmerge(map);
        restoredHandlers(map);
        System.out.println(
                "PASS: Ancient Generator green prize boxes break, placed floor crowns collect, the hatch spawns its Battlepod, Retrodes emerge on spawn, and pod-loot/monitor handlers stay populated");
    }

    private static void greenPrizeBoxBreaks(org.tortodrone.core.world.MapScene map) throws Exception {
        var box = map.content().entries().stream()
                .filter(e -> e.spec().text("config", "").equals(TRAINING_BOX))
                .findFirst()
                .orElseThrow();
        check(box.spec().integer("damage-mask", 0) == 3, "the green prize box accepts the native damage mask");
        check(box.spec().flag("block-damage", false), "the green prize box is a damageable block");
        check(map.loot().block(TRAINING_BOX) != null, "the green prize box resolves its shared training block table");

        var world = new SceneEntities(map.content().withEntries(List.of(box)), map.collision(), map.staticCollision());
        world.world(map.loot(), map.depth(), 1f);
        int boxId = world.actors().getFirst().id();
        int stamp = SceneClock.now() + 500;
        world.advance(stamp - 1, List.of(knight(box.x() + 5, box.y(), stamp - 1)));
        world.damage(
                new StarterCatalog.Model(
                        "DamageRegion",
                        Map.of(
                                "shape",
                                new FireCatalog.DataValue("Shape$Circle", Map.of("radius", 1f)),
                                "damage",
                                new FireCatalog.DataValue(
                                        "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                                        Map.of("flags", 2, "amount", 10f, "shouldReact", false)))),
                box.x(),
                box.y(),
                0,
                stamp,
                219);
        check(world.actor(boxId) == null, "one hit breaks the green prize box");
        var drops = pickups(world);
        check(!drops.isEmpty(), "breaking the green prize box pays its shared crown/heat table: " + drops.size());
        check(
                drops.stream()
                        .allMatch(e -> e.spec.text("pickup-item", "").startsWith("Instant/Crown/")
                                || e.spec.integer("pickup-heat", 0) > 0),
                "the green prize box drops only its authored crowns and heat");

        // The mission's real green boxes carry the same breakable fields, not an inert block.
        long boxes = map.content().entries().stream()
                .filter(e -> e.spec().text("config", "").equals(TRAINING_BOX))
                .filter(e ->
                        e.spec().integer("damage-mask", 0) == 3 && !e.spec().flag("block-damage", true))
                .count();
        check(
                boxes == 0
                        && map.content().entries().stream()
                                        .filter(e -> e.spec().text("config", "").equals(TRAINING_BOX))
                                        .count()
                                > 0,
                "every placed Ancient Generator green box is breakable");
    }

    private static void placedFloorCrownCollects(org.tortodrone.core.world.MapScene map) {
        var crown = map.content().entries().stream()
                .filter(e -> e.spec().text("config", "").equals(CROWN)
                        && e.spec().text("kind", "").equals("Pickup"))
                .findFirst()
                .orElseThrow();
        check(
                crown.spec().text("pickup-item", "").equals("Instant/Crown/Copper Crown"),
                "the placed floor crown carries its native Instant/Crown award");
        check(crown.spec().flag("pickup-party", false), "the placed floor crown is a native party pickup");
        check(crown.spec().integer("lifespan", -1) == 0, "the placed floor crown never expires");

        var world =
                new SceneEntities(map.content().withEntries(List.of(crown)), map.collision(), map.staticCollision());
        world.world(map.loot(), map.depth(), 1f);
        int now = SceneClock.now();
        var player = knight(crown.x(), crown.y(), now);
        world.advance(now, List.of(player));
        check(world.takePickups(player.id()).isEmpty(), "the placed crown waits its native one-second activation");
        world.advance(now + 1000, List.of(player));
        var claims = world.takePickups(player.id());
        check(
                claims.size() == 1 && claims.getFirst().item().equals("Instant/Crown/Copper Crown"),
                "a knight standing on a placed floor crown claims the native crown: " + claims);
    }

    private static void hatchSpawnsBattlepodAndRetrodesEmerge(org.tortodrone.core.world.MapScene map) {
        var world = new SceneEntities(map.content(), map.collision(), map.staticCollision(), new Random(7), true, 1000);
        world.world(map.loot(), map.depth(), 1f);
        int stamp = 2000;
        world.advance(stamp, List.of());
        world.signal("spawn 1e", "activate", stamp, "entry:3591");
        world.advance(stamp, List.of());

        var hatch = live(world, HATCH);
        check(hatch.size() == 1, "the Battlepod hatch is placed once: " + hatch.size());
        check(hatch.getFirst().state == 1, "the hatch enters its spawned state on activate");
        var pods = live(world, BATTLEPOD);
        check(pods.size() == 1, "the hatch state action spawns one Battlepod: " + pods.size());
        var pod = pods.getFirst();
        check(
                Arrays.asList(pod.spec.text("tags", "").split(",")).contains("wave battlepod"),
                "the Battlepod keeps the wave tag watched by its defeat trigger: " + pod.spec.text("tags", ""));
        check(
                pod.spec.text("loot-choice", "").equals("primary")
                        && pod.spec.text("loot-size", "").equals("large"),
                "the Battlepod keeps its authored Primary/Large loot handler");
        check(
                pod.health > 0 && pod.activity == 3 && pod.spec.integer("activate-time", 0) == 3500,
                "the spawned Battlepod starts alive in its native activation activity");

        world.advance(stamp + 1600, List.of());
        var retrodes = live(world, RETRODE);
        check(retrodes.size() == 2, "the spawn wave triggers two Retrodes: " + retrodes.size());
        for (var retrode : retrodes) {
            check(
                    retrode.activity == 3,
                    "a scripted Retrode starts in the native emerge activity despite activate=false: "
                            + retrode.activity);
            check(
                    retrode.health > 0 && retrode.spec.integer("activate-time", 0) > 0,
                    "the Retrode keeps its native activate time and health");
            check(
                    Math.abs(retrode.x - 133f) < 0.01f && Math.abs(retrode.y - 149f) < 0.01f
                            || Math.abs(retrode.x - 141f) < 0.01f && Math.abs(retrode.y - 148f) < 0.01f,
                    "the Retrode spawns on one of its authored markers: " + retrode.x + "," + retrode.y);
        }
    }

    private static void restoredHandlers(org.tortodrone.core.world.MapScene map) throws Exception {
        var podLoot = map.content().entries().stream()
                .filter(e -> e.key().equals("3545") && e.spec().text("kind", "").equals("SceneTrigger"))
                .findFirst()
                .orElseThrow();
        var lootAction = SceneActions.rule(podLoot).action();
        check(
                lootAction instanceof SceneActions.Limited limited
                        && limited.action() instanceof SceneActions.TableSpawn spawn
                        && spawn.table().equals("auto_item_materials")
                        && spawn.perMember(),
                "the restored pod-loot trigger exports its per-member AutoItem Materials table spawn");

        var monitor = map.content().entries().stream()
                .filter(e -> e.key().equals("3473") && e.spec().text("kind", "").equals("SceneTrigger"))
                .findFirst()
                .orElseThrow();
        var timerAction = SceneActions.rule(monitor).action();
        check(
                timerAction instanceof SceneActions.Timer timer
                        && timer.interval() == 1000
                        && timer.limit() == 0
                        && timer.action() instanceof SceneActions.Signal signal
                        && signal.tag().equals("intro_monitor")
                        && signal.name().equals("next"),
                "the restored interval monitor exports its one-second intro_monitor next timer");

        var trigger = new SceneContent.Entry(
                "9999",
                0,
                0,
                0,
                new SceneContent.Spec(Map.of(
                        "config",
                        "Trigger/One Time Action",
                        "kind",
                        "SceneTrigger",
                        "handler-index",
                        "0",
                        "event",
                        "signal-start",
                        "watch-tag",
                        "table test",
                        "signal",
                        "activate",
                        "state-key",
                        "9999:0",
                        "action",
                        Json.stringify(
                                Map.of("kind", "table-spawn", "table", "monster_scaled_crown", "perMember", false)))));
        var world = new SceneEntities(
                new SceneContent(List.of(trigger), Map.of()),
                SceneWeaponsTest.openTerrain(),
                SceneCollision.empty(),
                new Random(7),
                true,
                1000);
        world.world(map.loot(), map.depth(), 1f);
        int stamp = 2000;
        var player = knight(0, 0, stamp);
        world.advance(stamp, List.of(player));
        world.signal("table test", "activate", stamp, "entry:9999");
        world.advance(stamp + 1, List.of(player));
        var drops = pickups(world);
        check(
                drops.size() == 1
                        && drops.getFirst().spec.text("pickup-item", "").startsWith("Instant/Crown/"),
                "a scene table-spawn action drops its shared loot table at the source entry");
    }

    private static List<SceneEntity> live(SceneEntities world, String config) {
        return world.entityValues().stream()
                .filter(e -> !e.entrySource()
                        && e.destroyed == Integer.MAX_VALUE
                        && e.config.name().equals(config))
                .toList();
    }

    private static List<SceneEntity> pickups(SceneEntities world) {
        return world.entityValues().stream()
                .filter(e -> !e.entrySource() && e.kind.equals("Pickup") && e.destroyed == Integer.MAX_VALUE)
                .toList();
    }

    private static ActorState knight(float x, float y, int now) {
        return new ActorState(
                219,
                1001,
                "Knight",
                0,
                now,
                x,
                y,
                0,
                0,
                0,
                0,
                now,
                new StarterCatalog.Model("Character/PC/Level", Map.of()),
                false);
    }
}
