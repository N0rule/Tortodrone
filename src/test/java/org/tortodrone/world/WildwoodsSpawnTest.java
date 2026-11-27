package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/**
 * Bug 25, the missing spawns: every Gloaming Wildwoods monster placement is a
 * {@code Character/Monster/Generic/* Spawn} marker whose {@code Trigger/One Time Action} runs
 * {@code DungeonActionConfig$ActivateMonster} over a {@code SpawnTableConfig$DepthListEntry}. The
 * exporter used to require a single-actor table root, so the whole handler was dropped and no floor
 * placed a monster; it now resolves the band the floor's own depth selects. The Lair's boss arrives
 * through the same action, from {@code Monster/Single Family/Beast/Scaled - Snarbolax}.
 */
public final class WildwoodsSpawnTest {
    private static final int PATH = 380;
    private static final int LAIR = 384;
    private static final String WOLVER = "Character/NPC/Monster/Beast/Wolver/Wolver/Wolver 1";
    private static final String SNARBOLAX = "Character/NPC/Monster/Boss/Snarbolax/Snarbolax";

    public static void main(String[] args) throws Exception {
        var maps = ContentManager.load(Path.of(".")).scenes();
        var path = maps.scene(PATH);
        var spawns = spawns(path.content());
        int total = spawns.values().stream().mapToInt(List::size).sum();
        check(total >= 40, "the Terrilous Trail carries its authored monster spawns: " + total);
        check(
                spawns.keySet().stream().allMatch(config -> config.startsWith("Character/NPC/Monster/")),
                "every exported Wildwoods spawn is a monster: " + spawns.keySet());
        var wolver = spawns.get(WOLVER);
        check(wolver != null && wolver.size() == 18, "the depth-5 band picks the first Wolver band: " + wolver);
        // The floor's own depth chooses the band: bands 2 and 3 start at depth 9, outside depth 5.
        check(
                spawns.keySet().stream()
                        .noneMatch(config -> config.endsWith("Wolver 2") || config.endsWith("Wolver 3")),
                "a depth-5 floor spawns no deeper Wolver band: " + spawns.keySet());
        check(
                wolver.getFirst().get("health").equals("40.0"),
                "the spawned Wolver keeps its native health: "
                        + wolver.getFirst().get("health"));

        // The authored trigger is what the scene runs; the placement's own signal spawns the monster.
        var trigger = trigger(path.content(), spawns);
        var world = new SceneEntities(path.content(), path.collision(), path.staticCollision());
        int before = world.actors().size();
        int stamp = SceneClock.now() + 1000;
        world.signal(trigger.entry().spec().text("watch-tag", ""), "activate", stamp, "test");
        world.advance(stamp, List.of());
        var created = world.actors().stream()
                .filter(actor -> actor.config().name().equals(trigger.spawn()))
                .toList();
        // One authored wave tag covers several markers, so the signal spawns each of its monsters.
        var anchors = path.content().entries().stream()
                .filter(entry -> entry.spec().text("kind", "").equals("SceneAnchor"))
                .filter(entry -> java.util.Arrays.asList(
                                entry.spec().text("source-tags", "").split(","))
                        .contains(trigger.entry().spec().text("watch-tag", "")))
                .toList();
        check(
                !created.isEmpty() && world.actors().size() == before + anchors.size(),
                "the Wildwoods wave tag puts one monster on each of its markers: "
                        + (world.actors().size() - before) + " of " + anchors.size() + ", "
                        + created.size() + " of them the authored " + trigger.spawn());
        check(
                created.stream()
                        .allMatch(actor -> anchors.stream()
                                .anyMatch(anchor -> anchor.x() == actor.x() && anchor.y() == actor.y())),
                "every spawned monster arrives at its own spawn marker");
        var monster = world.entity(created.getFirst().id());
        check(
                monster.health == Float.parseFloat(trigger.health()) && monster.health > 0,
                "the spawned monster is alive with the native health it was exported with: " + monster.health);
        check(monster.activity == 3, "the spawned monster starts in the native spawning activity");

        var lair = maps.scene(LAIR);
        var boss = spawns(lair.content()).get(SNARBOLAX);
        check(
                boss != null
                        && boss.size() == 1
                        && "snarbolax boss".equals(boss.getFirst().get("tags")),
                "the Lair's Repeat Action spawns the Snarbolax as the boss trigger: " + boss);
        var lairWorld = new SceneEntities(lair.content(), lair.collision(), lair.staticCollision());
        var bossTrigger = trigger(lair.content(), spawns(lair.content()));
        lairWorld.signal(bossTrigger.entry().spec().text("watch-tag", ""), "activate", stamp, "test");
        lairWorld.advance(stamp, List.of());
        var bossEntity = lairWorld.actors().stream()
                .filter(actor -> actor.config().name().equals(SNARBOLAX))
                .map(actor -> lairWorld.entity(actor.id()))
                .findFirst()
                .orElseThrow();
        check(
                "snarbolax boss".equals(bossEntity.spec.text("tags", "")) && bossEntity.health > 0,
                "the Snarbolax keeps the tag its defeat trigger watches: " + bossEntity.spec.text("tags", ""));
        System.out.println("PASS: the Wildwoods floors spawn their authored monsters and the Snarbolax boss");
    }

    /** Every monster spawn an exported trigger can reach, keyed by the config it spawns. */
    static Map<String, List<Map<String, String>>> spawns(SceneContent content) throws Exception {
        var found = new LinkedHashMap<String, List<Map<String, String>>>();
        for (var entry : content.entries()) {
            if (entry.spec().text("action", "").isEmpty()) continue;
            for (var fields : CrashSiteMonsterCombatTest.spawnFields(
                    SceneActions.rule(entry).action())) {
                if (!"Monster".equals(fields.get("kind")) || fields.get("config") == null) continue;
                if (!fields.get("config").startsWith("Character/NPC/Monster/")) continue;
                found.computeIfAbsent(fields.get("config"), key -> new ArrayList<>())
                        .add(fields);
            }
        }
        return found;
    }

    private record Trigger(SceneContent.Entry entry, String spawn, String health) {}

    /** The first authored trigger that spawns one of the given monster configs. */
    private static Trigger trigger(SceneContent content, Map<String, List<Map<String, String>>> spawns)
            throws Exception {
        for (var entry : content.entries()) {
            if (entry.spec().text("action", "").isEmpty()) continue;
            for (var fields : CrashSiteMonsterCombatTest.spawnFields(
                    SceneActions.rule(entry).action()))
                if ("Monster".equals(fields.get("kind")) && spawns.containsKey(fields.get("config")))
                    return new Trigger(entry, fields.get("config"), fields.get("health"));
        }
        throw new AssertionError("No Wildwoods spawn trigger carries a monster");
    }
}
