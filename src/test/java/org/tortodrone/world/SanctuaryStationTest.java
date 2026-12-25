package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.Yaml;
import org.tortodrone.core.town.TownCatalog;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.resources.MapYaml;

/**
 * The imported Shadow Lair Sanctuary serves its alchemy machine from the native prop itself.
 *
 * <p>The scene import proves the binding; this pins the committed content: the shrine's action
 * data becomes a catalogue station, its recipe order is the native order the stock client
 * indexes, and every served recipe is a real Shadow Lair row with its five-star price and orbs.
 */
public final class SanctuaryStationTest {
    private static final List<String> NATIVE_ORDER = List.of(
            "Armor/Snarbolax Coat",
            "Helm/Snarbolax Cap",
            "Armor/Ice Queen Mail",
            "Helm/Ice Queen Crown",
            "Armor/Mercurial Demo Suit",
            "Helm/Mercurial Demo Helm",
            "Armor/Heavenly Iron Armor",
            "Helm/Heavenly Iron Helm",
            "Armor/Arcane Salamander Suit",
            "Helm/Arcane Salamander Mask",
            "Armor/Almirian Crusader Armor",
            "Helm/Almirian Crusader Helm");

    public static void main(String[] args) throws Exception {
        // The committed map is source format, so compile it the way the loader does before binding.
        var prepared = MapYaml.prepare(Path.of("content/maps/level/sanctuary"), Path.of("content/shared"));
        var descriptor = prepared.descriptor();
        check("50332099".equals(descriptor.getProperty("zone-id")), "the Sanctuary keeps its native zone");
        var content = SceneContent.load(prepared.content(), descriptor.getProperty("scene-sha256"));
        var shrine = content.entries().stream()
                .filter(entry -> entry.spec().text("town-kind", "").equals("OpenCatalogCrafter"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The Sanctuary binds no native alchemy station"));
        check(shrine.key().equals("41"), "the alchemy shrine is the native entry 41");
        var spec = shrine.spec();
        check(
                spec.text("config", "").equals("Shop/Sanctuary/Alchemy Shrine"),
                "the station keeps the native prop config that names its prompt");
        check(spec.text("interaction-action", "").equals("Interact"), "the stock prop action is Interact");

        var station = TownCatalog.sceneStation(spec);
        check(station != null, "a native catalogue prop resolves to a scene station");
        assert station != null;
        check(
                station.actor().equals("Shop/Sanctuary/Alchemy Shrine")
                        && station.kind().equals("OpenCatalogCrafter")
                        && station.group().equals("NORMAL"),
                "the station keeps the native catalogue kind and group");
        // A stock catalogue request is an index into this list, so the order is wire data.
        check(station.recipes().equals(NATIVE_ORDER), "the station serves the native recipe order");

        var rows = new HashMap<String, Map<?, ?>>();
        var yaml = Yaml.read(Path.of("content/town/recipes.yml"));
        for (Object value : (List<?>) yaml.get("recipes")) {
            var row = (Map<?, ?>) value;
            rows.put(String.valueOf(row.get("config")), row);
        }
        for (String recipe : NATIVE_ORDER) {
            var row = rows.get(recipe);
            check(row != null, "the station recipe is authored content: " + recipe);
            var crowns = (List<?>) row.get("crowns");
            var orbs = (List<?>) row.get("useOrbs");
            check(
                    crowns != null
                            && crowns.size() == 6
                            && ((Number) crowns.get(5)).intValue() == 5000
                            && orbs != null
                            && orbs.size() == 6
                            && orbs.stream().allMatch(Boolean.TRUE::equals),
                    "a five-star Shadow Lair craft costs 5,000 crowns and eternal orbs: " + recipe);
            var ingredients = (List<?>) row.get("ingredients");
            long precursors = ingredients == null
                    ? 0
                    : ingredients.stream()
                            .map(ingredient -> (Map<?, ?>) ingredient)
                            .filter(ingredient -> "LevelItem".equals(ingredient.get("kind")))
                            .count();
            check(precursors == 1, "the craft upgrades one native level item: " + recipe);
        }
        System.out.println("PASS: Sanctuary alchemy shrine serves the 12 native Shadow Lair recipes");
    }
}
