package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.ContentManager;

/** The expanded combat lab keeps every gallery pad, mineral node, hazard and trap wired to
 *  stock native bindings. The 24 consumables spawn stock Item/Drop actors with their own
 *  colorized icons, Vitapod +30 uses stock Item/Equip and Heart 3 keeps its native heart pickup. */
public final class CombatLabGalleryTest {
    private static final String DROP_ACTOR = "Item/Drop",
            DROP_TEXTURE = "2D/File/Colorized (Multiple)/Default",
            DROP_FAILURE_EFFECT = "Player/Full Inventory",
            DROP_COLORIZATION = "com.threerings.opengl.renderer.config.ColorizationConfig";
    private static final List<String> GALLERY_ITEMS = List.of(
            "Pickup/Vial/Ultra Fire Vial",
            "Pickup/Vial/Ultra Freeze Vial",
            "Pickup/Vial/Ultra Shock Vial",
            "Pickup/Vial/Ultra Poison Vial",
            "Pickup/Vial/Ultra Sleep Vial",
            "Pickup/Vial/Ultra Stun Vial",
            "Pickup/Vial/Ultra Curse Vial",
            "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Freeze Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Shock Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Poison Barrier, Ultra",
            "Pickup/Capsule/Health Capsule",
            "Pickup/Capsule/Super Health Capsule",
            "Pickup/Capsule/Ultra Health Capsule",
            "Pickup/Capsule/Remedy Capsule",
            "Pickup/Capsule/Buffs/Attack Booster",
            "Pickup/Capsule/Buffs/Defense Booster",
            "Pickup/Capsule/Orbital Line",
            "Pickup/Capsule/Blazing Speed",
            "Pickup/Capsule/Shadow Espresso",
            "Pickup/Capsule/Cursed Idol",
            "Pickup/Capsule/Mecha Knight Kit",
            "Pickup/Capsule/Artillery Beacon",
            "Pickup/Capsule/Auto Turret Kit");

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
                "PASS: the combat lab gallery spawns 24 stock Item/Drop consumables with their own icons, Heart 3 and the stock Item/Equip Vitapod +30 at a 5 s respawn, five mineral nodes, stock hazards, an alternating spike pair behind a plate/lever and the Sanctuary shrine");
    }

    private static void galleryPads(SceneEntities world) throws Exception {
        var pads = world.entityValues().stream()
                .filter(e -> e.kind.equals("Generator") && e.binding.key().startsWith("gallery_"))
                .toList();
        check(GALLERY_ITEMS.size() == 24, "the gallery table carries all 24 stock configs");
        check(pads.size() == 26, "the lab authors 24 gallery pads plus Heart 3 and Vitapod +30");
        check(
                pads.stream().allMatch(e -> e.spec.integer("delay", 0) == 5000),
                "every gallery pad respawns its child after five seconds");
        for (var pad : pads)
            check(
                    world.entityValues().stream()
                            .anyMatch(e -> e.kind.equals("Pickup") && e.pad == pad && e.destroyed == Integer.MAX_VALUE),
                    "the gallery pad " + pad.binding.key() + " spawns its stock pickup on load");
        var authored = new HashSet<String>();
        for (String config : GALLERY_ITEMS) {
            var pad = pads.stream()
                    .filter(e -> config.equals(e.spec.text("child.pickup-item", "")))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("missing gallery pad for " + config));
            authored.add(config);
            consumableDrop(world, pad, config);
        }
        check(authored.size() == 24, "every gallery entry has its own pad");
        check(
                world.content().items().keySet().containsAll(authored),
                "every gallery config has its prepared scene item row");
        for (String capsule : List.of(
                "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra",
                "Pickup/Capsule/Orbital Barrier/Freeze Barrier, Ultra",
                "Pickup/Capsule/Orbital Barrier/Shock Barrier, Ultra",
                "Pickup/Capsule/Orbital Barrier/Poison Barrier, Ultra",
                "Pickup/Capsule/Orbital Line",
                "Pickup/Capsule/Blazing Speed",
                "Pickup/Capsule/Mecha Knight Kit",
                "Pickup/Capsule/Artillery Beacon",
                "Pickup/Capsule/Auto Turret Kit")) {
            var row = world.content().items().get(capsule);
            check(
                    row != null
                            && row.text("kind", "").equals("capsule")
                            && org.tortodrone.world.SceneWeapons.usable(
                                    FireCatalog.actionJson(row.text("use-action", ""))),
                    "the prepared combat lab executable capsule row is retained: " + capsule);
        }
        var vial = world.content().items().get("Pickup/Vial/Fire Vial");
        check(
                vial != null && vial.text("kind", "").equals("vial"),
                "the prepared combat lab keeps the base Fire Vial row for its respawn pad");
        var table = pads.stream()
                .filter(e -> GALLERY_ITEMS.contains(e.spec.text("child.pickup-item", "")))
                .toList();
        check(table.size() == 24, "the gallery table holds the 24 consumable pads");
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

    private static void consumableDrop(SceneEntities world, SceneEntity pad, String config) throws Exception {
        check(DROP_ACTOR.equals(pad.spec.text("child.config", "")), "gallery pad for " + config + " spawns Item/Drop");
        check(
                "Dynamic/Misc/Respawn Pad".equals(pad.spec.config().name()),
                "the gallery pad actor is a stock Respawn Pad");
        var child = pad.spec.child().config();
        check(child.name().equals(DROP_ACTOR), "the gallery child config is Item/Drop: " + child.name());
        check(child.equals(pad.spec.config().arguments().get("Actor")), "the pad Actor argument matches its child");
        var arguments = child.arguments();
        check(
                arguments.get("Item") instanceof StarterCatalog.Model item
                        && item.name().equals(config),
                "Item/Drop carries the gallery item " + config);
        check(
                arguments.get("Failure Effect") instanceof StarterCatalog.Model effect
                        && effect.name().equals(DROP_FAILURE_EFFECT),
                "Item/Drop carries the native full-inventory failure effect");
        check("Large".equals(arguments.get("Scale")), "gallery consumables are drawn Large");
        check("item".equals(arguments.get("Variant")), "the gallery drop uses the item variant");
        check(Boolean.FALSE.equals(arguments.get("Party")), "a gallery consumable is a single-claim drop");
        check(Boolean.FALSE.equals(arguments.get("Loot")), "the gallery drop is not a loot-table grant");
        var itemRow = world.content().items().get(config);
        check(itemRow != null, "the gallery item has a prepared scene row: " + config);
        check(
                arguments.get("Texture") instanceof StarterCatalog.Model,
                "Item/Drop carries the item's colorized icon model");
        var texture = (StarterCatalog.Model) arguments.get("Texture");
        check(texture.name().equals(DROP_TEXTURE), "the drop texture is the stock colorized icon config");
        check(
                itemRow.text("icon-file", "").equals(texture.arguments().get("File")),
                "the drop texture uses the item's own icon file: " + config);
        check(
                texture.arguments().get("Colorizations") instanceof FireCatalog.ListValue colors
                        && colors.componentType().equals(DROP_COLORIZATION),
                "the drop texture carries stock colorizations");
        var colors = (FireCatalog.ListValue) texture.arguments().get("Colorizations");
        var icon = FireCatalog.modelJson(itemRow.text("icon-colorizations", ""));
        check(
                icon.arguments().get("colorizations") instanceof FireCatalog.ListValue expected
                        && expected.values().equals(colors.values()),
                "the drop texture colorizations match the stock item icon: " + config);
    }

    private static void heartAndVitapod(SceneEntities world) {
        var heart = pad(world, "gallery_heart_3");
        check(
                "Item/Consumable/Hearts/Heart 3".equals(heart.spec.text("child.config", "")),
                "Heart 3 uses the stock heart model");
        check(
                heart.spec.config().arguments().get("Actor") instanceof StarterCatalog.Model actor
                        && actor.name().equals("Item/Consumable/Hearts/Heart 3")
                        && actor.arguments().isEmpty(),
                "Heart 3 keeps its genuine stock actor config without parameters");
        check(heart.spec.integer("child.pickup-heal", 0) == 120, "Heart 3 heals 120 on pickup");
        check(
                "Player/Max Health".equals(heart.spec.text("child.failure-effect", "")),
                "Heart 3 refuses pickup at full health");
        var vitapod = pad(world, "gallery_vitapod_30");
        check("Item/Equip".equals(vitapod.spec.text("child.config", "")), "Vitapod +30 spawns stock Item/Equip");
        var child = vitapod.spec.child().config();
        check(child.name().equals("Item/Equip"), "the Vitapod child config is Item/Equip: " + child.name());
        check(
                child.equals(vitapod.spec.config().arguments().get("Actor")),
                "the Vitapod pad Actor argument matches its child");
        var arguments = child.arguments();
        check(
                arguments.get("Dungeon Item") instanceof StarterCatalog.Model item
                        && item.name().equals("Gear/Dungeon/Vitapod/Health +30"),
                "Item/Equip grants the stock Vitapod +30 dungeon gear");
        check(
                arguments.get("Failure Effect") instanceof StarterCatalog.Model effect
                        && effect.name().equals("Player/Better Vitapod"),
                "Item/Equip carries the stock better-vitapod failure effect");
        check(
                arguments.get("Model") instanceof StarterCatalog.Model model
                        && model.name().equals("item/consumable/vitapod/model.dat")
                        && "Vitapod".equals(model.arguments().get("Variant"))
                        && "30".equals(model.arguments().get("number")),
                "Item/Equip draws the Vitapod +30 stock model");
        check(
                "Gear/Dungeon/Vitapod/Health +30".equals(vitapod.spec.text("child.pickup-item", "")),
                "Vitapod +30 grants the stock dungeon gear");
        check(vitapod.spec.flag("child.pickup-transient", false), "the Vitapod is a temporary dungeon pickup");
        check(vitapod.spec.integer("child.pickup-equip-slot", -1) == 12, "Vitapod +30 equips the dungeon slot");
        check(
                "Circle".equals(vitapod.spec.text("child.shape", ""))
                        && Math.abs(vitapod.spec.number("child.radius", 0) - .4f) < .001f
                        && vitapod.spec.flag("child.is-static", false)
                        && vitapod.spec.integer("child.collision-flags", 0) == 16
                        && vitapod.spec.integer("child.collision-mask", 0) == 3
                        && vitapod.spec.integer("child.lifespan", -1) == 0
                        && vitapod.spec.number("child.vacuum-expansion", -1) == 0
                        && vitapod.spec.number("child.vacuum-speed", -1) == 0,
                "Vitapod +30 keeps the stock Item/Equip pickup shape and vacuum defaults");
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
