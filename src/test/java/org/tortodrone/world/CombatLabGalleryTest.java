package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/** The expanded combat lab keeps every gallery pad, mineral node, hazard and trap wired to
 *  stock native bindings. The gallery entry table is the single source for its 24 item pads. */
public final class CombatLabGalleryTest {
    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(1500);
        var world = new SceneEntities(map.content(), map.collision());
        int stamp = SceneClock.now() + 7000;

        galleryPads(world);
        heartAndVitapod(world);
        minerals(world);
        hazards(world, map.content());
        trapCorridor(world, stamp);
        shrine(map.content());
        System.out.println(
                "PASS: the combat lab gallery keeps 24 stock pickup pads plus Heart 3 and Vitapod +30 at a 5 s respawn, five mineral nodes, stock hazards, an alternating spike pair behind a plate/lever and the Sanctuary shrine");
    }

    private static void galleryPads(SceneEntities world) throws Exception {
        var raw = (Map<?, ?>) Json.parse(Files.readString(Path.of("content/maps/test/combat_lab/gallery-items.json")));
        var rows = (List<?>) raw.get("items");
        var pads = world.entityValues().stream()
                .filter(e -> e.kind.equals("Generator") && e.binding.key().startsWith("gallery_"))
                .toList();
        check(rows.size() == 24, "the gallery entry table carries all 24 stock configs");
        check(pads.size() == 26, "the lab authors 24 gallery pads plus Heart 3 and Vitapod +30");
        check(
                world.entityValues().stream()
                        .filter(e ->
                                e.kind.equals("Generator") && e.binding.key().startsWith("gallery_"))
                        .allMatch(e -> e.spec.integer("delay", 0) == 5000),
                "every gallery pad respawns its child after five seconds");
        var authored = new HashSet<String>();
        for (var row : rows) {
            var values = (Map<?, ?>) row;
            String config = (String) values.get("config");
            var pad = pads.stream()
                    .filter(e -> config.equals(e.spec.text("child.pickup-item", "")))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("missing gallery pad for " + config));
            authored.add(config);
            check(
                    world.entityValues().stream()
                            .anyMatch(e -> e.kind.equals("Pickup") && e.pad == pad && e.destroyed == Integer.MAX_VALUE),
                    "the gallery pad for " + config + " spawns its stock pickup on load");
        }
        check(authored.size() == 24, "every gallery entry has its own pad");
        check(
                world.content().items().keySet().containsAll(authored),
                "every gallery config has its prepared scene item row");
        var table = pads.stream().filter(e -> e.x < 18).toList();
        check(
                table.stream().filter(e -> e.y > 0).count() == 12
                        && table.stream().filter(e -> e.y < 0).count() == 12,
                "the gallery splits twelve pads per side");
        var row = table.stream().filter(e -> e.y > 0).map(e -> e.x).sorted().toList();
        for (int index = 1; index < row.size(); index++)
            check(
                    Math.abs(row.get(index) - row.get(index - 1) - 2.4f) < .001f,
                    "gallery pads keep the 2.4 m row spacing");
    }

    private static void heartAndVitapod(SceneEntities world) {
        var heart = pad(world, "gallery_heart_3");
        check(
                "Item/Consumable/Hearts/Heart 3".equals(heart.spec.text("child.config", "")),
                "Heart 3 uses the stock heart model");
        check(heart.spec.integer("child.pickup-heal", 0) == 120, "Heart 3 heals 120 on pickup");
        check(
                "Player/Max Health".equals(heart.spec.text("child.failure-effect", "")),
                "Heart 3 refuses pickup at full health");
        var vitapod = pad(world, "gallery_vitapod_30");
        check(
                "Gear/Dungeon/Vitapod/Health +30".equals(vitapod.spec.text("child.pickup-item", "")),
                "Vitapod +30 grants the stock dungeon gear");
        check(vitapod.spec.integer("child.pickup-equip-slot", -1) == 12, "Vitapod +30 equips the dungeon slot");
    }

    private static void minerals(SceneEntities world) {
        var nodes = world.entityValues().stream()
                .filter(e -> e.binding.key().startsWith("gftest_mineral_"))
                .toList();
        check(nodes.size() == 5, "the lab authors one node per mineral family");
        check(
                nodes.stream()
                        .allMatch(e -> e.spec.integer("block-hits", 0) == 3 && e.spec.flag("block-damage", false)),
                "mineral nodes keep their stock three-hit breakable state");
        check(
                Set.of(
                                "Block/Mineral/Crimsonite Node",
                                "Block/Mineral/Dark Matter Node",
                                "Block/Mineral/Luminite Node",
                                "Block/Mineral/Moonstone Node",
                                "Block/Mineral/Valestone Node")
                        .equals(nodes.stream()
                                .map(e -> e.spec.text("config", ""))
                                .collect(java.util.stream.Collectors.toSet())),
                "all five stock mineral configs are present");
    }

    private static void hazards(SceneEntities world, SceneContent content) {
        var spikes = world.entityValues().stream()
                .filter(e -> e.binding.key().equals("gftest_spikes_a")
                        || e.binding.key().equals("gftest_spikes_b"))
                .toList();
        check(spikes.size() == 2, "the trap pair authors both spikes");
        check(
                spikes.stream()
                        .map(e -> e.cycle)
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(Set.of("A", "B2")),
                "the spikes use the inverse A and B2 presets");
        check(
                "B2".equals(content.cycles().get("A").text("inverse", ""))
                        && "A".equals(content.cycles().get("B2").text("inverse", "")),
                "the shared trap-cycle table keeps A and B2 inverse");
        check(
                world.entityValues().stream()
                        .filter(e -> e.kind.equals("Trap"))
                        .anyMatch(e -> e.spec.text("config", "").contains("Floor/Fire")),
                "the lab keeps a stock floor fire hazard");
        check(
                world.entityValues().stream()
                        .anyMatch(e -> e.spec.text("config", "").contains("Laser Objects/Roarmulus Laser")),
                "the lab keeps the Roarmulus laser");
        check(
                world.entityValues().stream()
                        .anyMatch(e -> e.spec.text("config", "").contains("Rocket Block/Fire Block")),
                "the lab keeps the Fire Block");
    }

    private static void trapCorridor(SceneEntities world, int stamp) {
        var key = world.entityValues().stream()
                .filter(e -> e.binding.key().equals("gftest_gold_key"))
                .findFirst()
                .orElseThrow();
        var door = world.entityValues().stream()
                .filter(e -> e.binding.key().equals("gftest_gold_door"))
                .findFirst()
                .orElseThrow();
        // A stock Original switch keeps its numeric source key as the entry key.
        var plate = world.entityValues().stream()
                .filter(e -> e.binding.key().equals("9100"))
                .findFirst()
                .orElseThrow();
        var spikes = world.entityValues().stream()
                .filter(e -> e.binding.key().equals("gftest_spikes_a"))
                .findFirst()
                .orElseThrow();
        check((door.flags & 4) == 0, "the gold door starts closed");
        check(world.carry(key.id, player(331, key.x, key.y, stamp), stamp), "the gold key is a scene lift");
        world.dropLift(key.id, player(331, door.x, door.y, stamp), stamp);
        check(
                (door.flags & 12) == 12 && world.actor(key.id) == null,
                "dropping the key at its stock door consumes it and starts the unlock");
        check("A".equals(spikes.cycle), "the spike pair starts on preset A");
        world.advance(stamp, List.of(player(332, plate.x, plate.y, stamp)));
        check(plate.state == 2, "standing on the stock plate presses it");
        check("B2".equals(spikes.cycle), "the pressed plate toggles the spikes to the inverse preset");
        world.advance(stamp + 1, List.of());
        check(plate.state == 0 && "A".equals(spikes.cycle), "releasing the plate resets the spikes");
    }

    private static void shrine(SceneContent content) {
        var shrine = content.entries().stream()
                .filter(e -> e.spec().text("config", "").equals("Shop/Sanctuary/Alchemy Shrine"))
                .findFirst()
                .orElseThrow();
        check("OpenCatalogCrafter".equals(shrine.spec().text("town-kind", "")), "the shrine opens the catalogue");
        check(
                shrine.spec().text("station-recipes", "").split(",").length == 12,
                "the shrine exposes its twelve stock recipes");
    }

    private static SceneEntity pad(SceneEntities world, String key) {
        return world.entityValues().stream()
                .filter(e -> e.binding.key().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private static ActorState player(int id, float x, float y, int stamp) {
        return new ActorState(
                id,
                id + 1000,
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
