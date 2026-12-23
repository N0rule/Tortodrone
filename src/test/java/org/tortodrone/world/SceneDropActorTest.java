package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/** Looted capsules and vials are retail {@code Item/Drop} actors, not item configs used as actors. */
public final class SceneDropActorTest {
    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(337);
        var content = map.content();
        var entities = new SceneEntities(content.withEntries(List.of()), SceneWeaponsTest.openTerrain());
        entities.world(map.loot(), map.depth(), 1f);
        check(entities.dropLoot("vial_tier_1", 0, 0, 0, SceneClock.now(), false), "the vial tier drops a vial");
        var drops = entities.actors().stream()
                .filter(a -> a.entity() != null && a.entity().kind().equals("Pickup"))
                .toList();
        check(drops.size() == 1, "one vial award creates one pickup: " + drops.size());
        var drop = drops.getFirst();
        var spec = entities.entity(drop.id()).spec;
        String itemConfig = spec.text("pickup-item", "");
        check(itemConfig.startsWith("Pickup/Vial/"), "the drop pays a native vial: " + itemConfig);
        check(
                spec.text("config", "").equals("Item/Drop"),
                "a vial is dropped by the retail Item/Drop actor: " + spec.text("config", ""));
        check(spec.flag("pickup-transient", false), "a looted vial joins the temporary quickbar");
        check(
                spec.text("failure-effect", "").equals("Player/Full Inventory"),
                "the vial's native full-inventory failure effect");
        var model = drop.config();
        check(model.name().equals("Item/Drop"), "the published actor config is Item/Drop");
        var arguments = model.arguments();
        check(
                arguments.get("Item") instanceof StarterCatalog.Model item
                        && item.name().equals(itemConfig),
                "Item/Drop carries the vial it pays");
        check(
                arguments.get("Failure Effect") instanceof StarterCatalog.Model effect
                        && effect.name().equals("Player/Full Inventory"),
                "Item/Drop carries the native failure effect");
        check("Large".equals(arguments.get("Scale")), "capsules and vials are drawn Large");
        check("item".equals(arguments.get("Variant")), "the drop uses the item variant");
        check(Boolean.FALSE.equals(arguments.get("Party")), "a vial is a single-claim drop");
        var item = content.items().get(itemConfig);
        check(
                arguments.get("Texture") instanceof StarterCatalog.Model texture
                        && texture.name().equals("2D/File/Colorized (Multiple)/Default")
                        && texture.arguments().get("File").equals(item.text("icon-file", ""))
                        && texture.arguments().get("Colorizations") instanceof FireCatalog.ListValue colors
                        && !colors.values().isEmpty(),
                "the drop texture is the vial's own colorized icon: " + arguments.get("Texture"));
        System.out.println("PASS: looted vials are retail Item/Drop actors with the item's icon and quickbar path");
    }
}
