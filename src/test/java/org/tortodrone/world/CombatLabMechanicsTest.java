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

/** The test map's authored mechanics use the stock scene bindings: the heal pad heals on its
 *  native one-second cadence, the damage pad hurts and reschedules a knight standing on it, the
 *  respawn pad spawns its native fire vial, the timed button opens its tagged door, and the
 *  breakable crate destroys on a normal hit. */
public final class CombatLabMechanicsTest {
    private static final String DAMAGE_BLOCK = "Block/Unbreakable/Clockworks, base";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(1500);
        int stamp = SceneClock.now() + 5000;

        authoredStations(map.content());
        authoredIcons(map.content());
        authoredDummies(new SceneEntities(map.content(), map.collision()));
        bagDamageTypes(new SceneEntities(map.content(), map.collision()), stamp);
        healPad(new SceneEntities(map.content(), map.collision()), stamp);
        damagePad(new SceneEntities(map.content(), map.collision()), stamp);
        respawnPad(new SceneEntities(map.content(), map.collision()));
        buttonOpensDoor(new SceneEntities(map.content(), map.collision()), stamp);
        crateBreaks(new SceneEntities(map.content(), map.collision()), stamp);
    }

    /** Every trade station the gftest probe drives is an authored scene actor. */
    private static void authoredStations(SceneContent content) {
        var sources = new HashSet<String>();
        for (var entry : content.entries()) sources.add(entry.spec().text("source-key", ""));
        for (String key : List.of(
                "gftest_shop",
                "gftest_harness",
                "gftest_depot",
                "gftest_arsenal",
                "gftest_auction",
                "gftest_accessorizer",
                "gftest_unbinder",
                "gftest_variant_maker",
                "gftest_crafter",
                "gftest_catalog_crafter",
                "gftest_guild_crafter",
                "gftest_event_crafter",
                "gftest_harvester_crafter",
                "gftest_krogmo")) check(sources.contains(key), "the combat lab authors the " + key + " station");
        check(
                content.entries().stream()
                        .anyMatch(e -> e.spec().text("config", "").equals("Shop/Sanctuary/Alchemy Shrine")),
                "the combat lab authors the Sanctuary alchemy shrine");
    }

    private static void authoredDummies(SceneEntities world) {
        var monsters = world.entityValues().stream()
                .filter(e -> e.kind.equals("Monster"))
                .toList();
        check(monsters.size() == 12, "the combat lab has six training bags and six zoo monsters");
        var bags = monsters.stream()
                .filter(e -> e.spec.text("config", "").contains("Training Bag"))
                .toList();
        check(bags.size() == 6, "the lab authors every training bag family once");
        check(
                bags.stream().allMatch(e -> e.spec.integer("health", 0) == 2000),
                "every training bag keeps its authored 2,000 health");
        var zoo = monsters.stream()
                .filter(e -> e.spec.text("config", "").contains("/Monster/"))
                .toList();
        check(zoo.size() == 6, "the monster zoo has six catalogue monsters");
        check(
                zoo.stream().allMatch(e -> e.spec.integer("health", 0) == 3000),
                "every zoo monster keeps its authored 3,000 health");
        check(
                zoo.stream()
                                .map(e -> e.spec.text("config", ""))
                                .collect(java.util.stream.Collectors.toSet())
                                .size()
                        == 6,
                "the zoo places six distinct stock monster configs");
        var bagDefenses = Map.of(
                "Beast", List.of(20f, 10f, 1420f, 20f),
                "Construct", List.of(20f, 1420f, 10f, 20f),
                "Fiend", List.of(20f, 10f, 20f, 1420f),
                "Gremlin", List.of(20f, 20f, 1420f, 10f),
                "Slime", List.of(20f, 1420f, 20f, 10f),
                "Undead", List.of(20f, 20f, 10f, 1420f));
        check(
                bags.stream()
                        .allMatch(e -> e.spec.integer("damage-mask", 0) == 3
                                && e.spec.integer("impulse-level", 0) == 20
                                && e.spec.flag("show-health", false)
                                && e.spec.number("speed", -1) == 0
                                && e.spec.number("targeted-speed", -1) == 0
                                && e.spec.number("turn-rate", -1) == 0),
                "every training bag carries the native damagable, passive, immovable visible-health stats");
        for (var bag : bags) {
            String family = bag.spec
                    .text("config", "")
                    .substring("Character/NPC/Advanced Training Gym/Training Bag/Training Bag, ".length());
            var expected = bagDefenses.get(family);
            check(
                    expected != null
                            && bag.spec.number("defense.normal", -1) == expected.get(0)
                            && bag.spec.number("defense.piercing", -1) == expected.get(1)
                            && bag.spec.number("defense.elemental", -1) == expected.get(2)
                            && bag.spec.number("defense.shadow", -1) == expected.get(3),
                    "training bag " + family + " keeps its stock family defenses");
        }
    }

    /** Family defense applies through the live damage path: a piercing hit lands on every bag
     * (they are targetable via damage-mask 3) and scales to each family's native defense. */
    private static void bagDamageTypes(SceneEntities world, int stamp) {
        var content = world.content();
        var expected =
                Map.of("Beast", 95f, "Construct", 13f, "Fiend", 95f, "Gremlin", 90f, "Slime", 13f, "Undead", 90f);
        for (var entry : expected.entrySet()) {
            var bag = bag(world, entry.getKey());
            float before = bag.health;
            world.damage(region(typed("Piercing", 100f)), bag.x, bag.y, 0, stamp, 219);
            float dealt = before - bag.health;
            check(
                    Math.abs(dealt - entry.getValue()) < .01f,
                    "a 100 piercing hit deals " + entry.getValue() + " to the " + entry.getKey() + " training bag (got "
                            + dealt + ")");
        }
        var beast = bag(world, "Beast");
        float before = beast.health;
        world.damage(region(typed("Elemental", 100f)), beast.x, beast.y, 0, stamp, 219);
        check(
                Math.abs((before - beast.health) - 13f) < .01f,
                "the Beast bag resists elemental damage with its 1420 defense");
        before = beast.health;
        world.damage(region(typed("Shadow", 100f)), beast.x, beast.y, 0, stamp, 219);
        check(
                Math.abs((before - beast.health) - 90f) < .01f,
                "the Beast bag takes 90 from shadow damage against its 20 defense");
        check(
                content.entries().stream()
                        .filter(e -> e.spec().text("config", "").contains("Training Bag"))
                        .allMatch(e -> e.spec().integer("damage-mask", 0) == 3),
                "the prepared scene keeps every bag's damage mask");
    }

    private static SceneEntity bag(SceneEntities world, String family) {
        return world.entityValues().stream()
                .filter(e -> e.spec.text("config", "").endsWith("Training Bag, " + family))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing training bag " + family));
    }

    private static FireCatalog.DataValue typed(String type, float amount) {
        return new FireCatalog.DataValue(
                "com.threerings.projectx.dungeon.config.DamageConfig$" + type,
                Map.of("flags", 2, "amount", amount, "shouldReact", true, "majorReact", false));
    }

    private static StarterCatalog.Model region(FireCatalog.DataValue damage) {
        return new StarterCatalog.Model(
                "DamageRegion",
                Map.of("shape", new FireCatalog.DataValue("Shape$Circle", Map.of("radius", .5f)), "damage", damage));
    }

    private static void authoredIcons(SceneContent content) {
        var icons = new HashSet<String>();
        for (var entry : content.entries()) {
            String icon = entry.spec().text("minimap-icon", "");
            if (!icon.isEmpty()) icons.add(icon);
        }
        for (String icon : List.of(
                "ui/minimap/vendor_auction.png", "ui/minimap/vendor_traininghall.png", "ui/minimap/supply_depot.png"))
            check(icons.contains(icon), "the combat lab station uses the stock minimap icon " + icon);
    }

    private static void healPad(SceneEntities world, int stamp) {
        var pad = world.entityValues().stream()
                .filter(e -> e.spec.flag("heal-pad", false))
                .findFirst()
                .orElseThrow();
        var healed = new ArrayList<Integer>();
        world.playerHeal((actor, amount) -> {
            healed.add(amount);
            return true;
        });
        var player = player(219, pad.x, pad.y, stamp);
        world.advance(stamp, List.of(player));
        check(healed.equals(List.of(40)), "the heal pad heals 40 on its first native cadence");
        world.advance(stamp + 1000, List.of(player));
        check(healed.equals(List.of(40, 40)), "the heal pad heals again one second later");
    }

    private static void damagePad(SceneEntities world, int stamp) {
        var pad = world.entityValues().stream()
                .filter(e -> e.kind.equals("Generator") && e.spec.model("generated-damage") != null)
                .findFirst()
                .orElseThrow();
        check(
                count(
                                world,
                                e -> e.kind.equals("Block")
                                        && e.spec.text("config", "").equals(DAMAGE_BLOCK))
                        == 1,
                "the damage pad spawns its unbreakable block on scene load");

        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        var player = player(220, pad.x, pad.y, stamp);
        world.advance(stamp, List.of(player));
        world.generate(pad, stamp);
        check(
                hits.stream().anyMatch(h -> h.actor() == player.id() && h.damage() != null),
                "a knight standing on the damage pad takes its authored generated damage");
        check(pad.nextGeneration == stamp + 5000, "blocked generation reschedules the damage pad by its native delay");

        world.advance(stamp + 1, List.of());
        world.generate(pad, stamp + 1);
        check(hits.size() == 1, "the damage pad only damages when a knight is on it at a generation tick");
        check(
                count(
                                world,
                                e -> e.kind.equals("Block")
                                        && e.spec.text("config", "").equals(DAMAGE_BLOCK))
                        == 2,
                "the damage pad spawns its block after the delayed retry");
        check(pad.nextGeneration == 0, "a successful generation clears the damage pad schedule");
    }

    private static void respawnPad(SceneEntities world) {
        var pad = world.entityValues().stream()
                .filter(e -> e.kind.equals("Generator")
                        && "Pickup/Vial/Fire Vial".equals(e.spec.text("child.pickup-item", "")))
                .findFirst()
                .orElseThrow();
        check(
                world.entityValues().stream()
                        .anyMatch(e -> e.kind.equals("Pickup") && e.pad == pad && e.destroyed == Integer.MAX_VALUE),
                "the respawn pad spawns its native fire vial on scene load");
        var vial = world.content().items().get("Pickup/Vial/Fire Vial");
        check(
                vial != null
                        && vial.text("kind", "").equals("vial")
                        && vial.text("lift.config", "").equals("Dynamic/Lift Objects/Throwing Vial")
                        && vial.text("use-action", "").contains("DamageRegionFromPoint"),
                "the combat lab carries the stock base Fire Vial item row its respawn pad uses");
    }

    private static void buttonOpensDoor(SceneEntities world, int stamp) {
        var button = world.entityValues().stream()
                .filter(e -> e.kind.equals("Switch")
                        && e.spec.text("switch-mode", "").equals("button"))
                .findFirst()
                .orElseThrow();
        var door = world.entityValues().stream()
                .filter(e -> e.kind.equals("Door"))
                .findFirst()
                .orElseThrow();
        check((door.flags & 4) == 0, "the lab door starts closed");
        world.advance(stamp, List.of(player(221, button.x, button.y, stamp)));
        check(button.state == 1, "stepping on the timed button presses it");
        check((door.flags & 4) != 0, "the button's native open signal opens its tagged door");
    }

    private static void crateBreaks(SceneEntities world, int stamp) {
        var crate = world.entityValues().stream()
                .filter(e -> e.kind.equals("Block")
                        && e.spec.text("damage-action", "").equals("destroy"))
                .findFirst()
                .orElseThrow();
        int id = crate.id;
        world.damage(hit(1, false), crate.x, crate.y, 0, stamp, 219);
        world.advance(stamp + 1, List.of());
        check(world.actor(id) == null, "a normal hit destroys the authored breakable crate");
    }

    private static long count(SceneEntities world, java.util.function.Predicate<SceneEntity> filter) {
        return world.entityValues().stream().filter(filter).count();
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

    private static StarterCatalog.Model hit(int flags, boolean major) {
        var damage = new FireCatalog.DataValue(
                "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                Map.of("flags", flags, "amount", 10f, "shouldReact", true, "majorReact", major));
        return new StarterCatalog.Model(
                "DamageRegion",
                Map.of(
                        "damage",
                        damage,
                        "damageFlags",
                        new FireCatalog.DataValue("int", Map.of("value", 1)),
                        "target",
                        new FireCatalog.DataValue("int", Map.of("value", 0))));
    }
}
