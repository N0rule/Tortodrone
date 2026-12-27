package org.tortodrone.character;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.server.ItemCommands;

public final class ItemCatalogTest {
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-item-catalog-");
        try {
            var catalog = ContentManager.load(Path.of(".")).items();
            Path file = home.resolve("catalog.json");
            ItemCatalog.write(file, catalog.entries());
            var loaded = ItemCatalog.load(file);
            check(
                    loaded.entries().equals(catalog.entries()),
                    "catalogue round trip preserves references/model argument types");
            var sword = loaded.require("weapon/sword/proto sword");
            check(
                    ((StarterCatalog.Model) sword.arguments(263).get("Weapon"))
                            .arguments()
                            .get("Colorization")
                            .equals(263),
                    "dynamic player color resolved within nested model");
            check(loaded.search("proto sword").size() == 1, "catalogue search handles spaces/case");
            int[] calls = {0};
            check(
                    ItemCommands.execute(
                                    "giveitem Alice Alice-Knight 2 Weapon/Sword/Proto Sword", loaded, (u, k, c, n) -> {
                                        calls[0]++;
                                        check(n == 2 && c.equals(sword.config()), "exact multiword reference parsed");
                                        return null;
                                    })
                            .contains("Granted 2"),
                    "shared command grants");
            for (String line : List.of(
                    "giveitem Alice Alice-Knight 0 Weapon/Sword/Proto Sword",
                    "giveitem Alice Alice-Knight 999 Weapon/Sword/Proto Sword",
                    "giveitem Alice Alice-Knight 1 Unknown/Item",
                    "giveitem Alice",
                    "giveitem Alice Bad--Name 1 Weapon/Sword/Proto Sword")) {
                try {
                    ItemCommands.execute(line, loaded, (u, k, c, n) -> {
                        calls[0]++;
                        return null;
                    });
                    throw new AssertionError("Invalid command accepted");
                } catch (IOException expected) {
                }
            }
            check(calls[0] == 1, "invalid commands never reach mutation boundary");
            var byId = new ItemCatalog(List.of(new ItemCatalog.Entry(
                    sword.config(), -123, "Sword", "m.sword", 0, false, sword.slot(), true, sword.modelArgs())));
            check(
                    byId.require("-123").config().equals(sword.config()),
                    "signed catalogue IDs resolve canonical references");
            check(
                    ItemCommands.execute("items -123", byId, (u, k, c, n) -> null)
                            .contains("[id=-123]"),
                    "search displays and accepts IDs");
            ItemCommands.execute("giveitem Alice Alice-Knight 2 -123", byId, (u, k, c, n) -> {
                check(c.equals(sword.config()), "ID resolved before storage");
                return null;
            });
            for (var c : List.of(
                    loaded,
                    new ItemCatalog(List.of(
                            new ItemCatalog.Entry(
                                    "One", 7, "Sword", "", 0, false, sword.slot(), true, sword.modelArgs()),
                            new ItemCatalog.Entry(
                                    "Two", 7, "Sword", "", 0, false, sword.slot(), true, sword.modelArgs()))))) {
                for (String id : List.of("0", "7", "999999999999999999999", "99999")) {
                    try {
                        c.require(id);
                        throw new AssertionError("Invalid/ambiguous ID accepted");
                    } catch (IOException expected) {
                    }
                }
            }
            var unsupported = new ItemCatalog(List.of(
                    new ItemCatalog.Entry("Recipe/Test", 1, "Recipe", "m.recipe", 2, false, null, false, Map.of())));
            try {
                unsupported.require("Recipe/Test");
                throw new AssertionError("Unsupported type accepted");
            } catch (IOException expected) {
            }
            var wrongFurniture = new ItemCatalog(List.of(new ItemCatalog.Entry(
                    "Invalid/Furniture",
                    99,
                    "Sword",
                    "m.sword",
                    0,
                    false,
                    WorldProfile.Slot.SWORD,
                    false,
                    false,
                    false,
                    ItemCatalog.Variant.FURNITURE_ITEM,
                    null,
                    sword.modelArgs())));
            try {
                wrongFurniture.require("Invalid/Furniture");
                throw new AssertionError("Wrong native furniture subtype accepted");
            } catch (IOException expected) {
            }
            String original = Files.readString(file);
            for (String invalid : List.of(
                    original.replace("\"version\": 2", "\"version\": 999"),
                    original.replaceFirst("\"stockId\":0", "\"stockId\":2147483648"),
                    original.replaceFirst("\"bindOnEquip\":true", "\"bindOnEquip\":\"true\""),
                    original.replaceFirst("\"type\":\"model\"", "\"type\":\"unknown\""),
                    "{\"format\":null,\"format\":\"tortodrone-items\",\"version\":1,\"items\":[]}",
                    original.substring(0, original.length() / 2))) {
                Files.writeString(file, invalid);
                try {
                    ItemCatalog.load(file);
                    throw new AssertionError("Invalid JSON accepted");
                } catch (IOException expected) {
                }
            }
            Path duplicates = home.resolve("duplicates.json");
            ItemCatalog.write(duplicates, List.of(sword, sword));
            try {
                ItemCatalog.load(duplicates);
                throw new AssertionError("Duplicate catalogue accepted");
            } catch (IOException expected) {
            }
            var typed = new ItemCatalog.Entry(
                    "Unicode/雪 \"Item\"",
                    -3,
                    "Trinket",
                    "m.item",
                    2,
                    false,
                    WorldProfile.Slot.TRINKET,
                    true,
                    true,
                    Map.of(
                            "float",
                            1.25f,
                            "integer",
                            -8,
                            "flag",
                            true,
                            "literal",
                            "playerColor",
                            "color",
                            new StarterCatalog.Colorization(5),
                            "trans",
                            new StarterCatalog.TransColorization(2, 4),
                            "custom",
                            new StarterCatalog.CustomColorization(12, .25f, -.5f, .75f),
                            "model",
                            new StarterCatalog.Model("nested", Map.of("Colorization", ItemCatalog.PlayerColor.VALUE))));
            Path types = home.resolve("types.json");
            ItemCatalog.write(types, List.of(typed));
            check(
                    ItemCatalog.load(types).entries().equals(List.of(typed)),
                    "JSON preserves float/integer, Unicode, booleans, colors, nested models and permanence");
            var artifact = new ItemCatalog.Entry(
                    "Item/Artifact/Test",
                    9,
                    "Artifact",
                    "m.artifact",
                    4,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    true,
                    true,
                    ItemCatalog.Variant.SEED_ITEM,
                    0x123456789abcdef0L,
                    Map.of());
            var energy = new ItemCatalog.Entry(
                    "Item/Energy/Test",
                    10,
                    "Energy",
                    "m.energy",
                    1,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    false,
                    true,
                    ItemCatalog.Variant.ITEM,
                    null,
                    Map.of());
            var upgrade = new ItemCatalog.Entry(
                    "Item/Upgrade/Test",
                    11,
                    "Upgrade",
                    "m.upgrade",
                    2,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    false,
                    false,
                    ItemCatalog.Variant.UPGRADE_ITEM,
                    null,
                    Map.of());
            var mineral = new ItemCatalog.Entry(
                    "Mineral/Dungeon/Meta Test",
                    12,
                    "MetaMineral",
                    "m.mineral",
                    2,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    false,
                    false,
                    ItemCatalog.Variant.LEVEL_ITEM,
                    null,
                    Map.of());
            var present = new ItemCatalog.Entry(
                    "Gear/Dungeon/Event/Winterfest/Present/Test",
                    13,
                    "Present",
                    "m.present",
                    2,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    false,
                    false,
                    ItemCatalog.Variant.LEVEL_ITEM,
                    null,
                    Map.of());
            var instant = new ItemCatalog.Entry(
                    "Instant/Test",
                    14,
                    "InstantAction",
                    "m.instant",
                    1,
                    false,
                    WorldProfile.Slot.OTHER,
                    false,
                    false,
                    false,
                    ItemCatalog.Variant.ITEM,
                    null,
                    Map.of());
            Path variants = home.resolve("variants.json");
            ItemCatalog.write(variants, List.of(artifact, energy, upgrade, mineral, present, instant));
            var variantCatalog = ItemCatalog.load(variants);
            check(
                    variantCatalog.require(artifact.config()).variant() == ItemCatalog.Variant.SEED_ITEM
                            && variantCatalog.require(artifact.config()).seed().equals(artifact.seed()),
                    "artifact seed subtype metadata round trips and remains grantable");
            check(
                    variantCatalog.require(energy.config()).locked()
                            && variantCatalog.find(upgrade.config()).variant() == ItemCatalog.Variant.UPGRADE_ITEM
                            && variantCatalog.find(upgrade.config()).grantable(),
                    "locked generic metadata and native inactive upgrade items remain grantable");
            check(
                    variantCatalog.require(mineral.config()).variant() == ItemCatalog.Variant.LEVEL_ITEM,
                    "MetaMineral uses the stock LevelItem variant in the generic inventory slot");
            check(
                    variantCatalog.require(present.config()).variant() == ItemCatalog.Variant.LEVEL_ITEM
                            && variantCatalog.require(instant.config()).variant() == ItemCatalog.Variant.ITEM,
                    "Present uses LevelItem while InstantAction uses the common Item payload");
            Path legacy = home.resolve("legacy.json");
            Files.writeString(
                    legacy,
                    "{\"format\":\"tortodrone-items\",\"version\":1,\"items\":[{\"config\":\"Legacy/Token\",\"stockId\":1,\"type\":\"Token\",\"nameKey\":\"m.token\",\"rarity\":0,\"stackable\":false,\"slot\":\"OTHER\",\"bindOnEquip\":false,\"permanent\":false,\"modelArguments\":{}}]}");
            check(
                    ItemCatalog.load(legacy).require("Legacy/Token").variant() == ItemCatalog.Variant.ITEM
                            && ItemCatalog.load(legacy).require("Legacy/Token").locked(),
                    "version 1 catalogues remain readable with stock-derived lock defaults");
            Path oldArtifact = home.resolve("legacy-artifact.json");
            Files.writeString(
                    oldArtifact,
                    "{\"format\":\"tortodrone-items\",\"version\":1,\"items\":[{\"config\":\"Item/Artifact/Legacy\",\"stockId\":2,\"type\":\"Artifact\",\"nameKey\":\"m.artifact\",\"rarity\":1,\"stackable\":false,\"slot\":\"OTHER\",\"bindOnEquip\":false,\"permanent\":true,\"modelArguments\":{}}]}");
            check(
                    !ItemCatalog.load(oldArtifact).find("Item/Artifact/Legacy").grantable(),
                    "version 1 artifact records without seed metadata stay indexed only");
            // A Dev compound costume carries a stock config graph: streamable data objects, arrays of
            // components, colour lists, maps, enums and nulls, with the player colour nested deeply.
            var offsets = new FireCatalog.DataValue(
                    "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets",
                    List.of(
                            new FireCatalog.FieldValue("clazz", "int", 13),
                            new FireCatalog.FieldValue("Colorization", "int", ItemCatalog.PlayerColor.VALUE),
                            new FireCatalog.FieldValue(
                                    "blend",
                                    "enum",
                                    new FireCatalog.EnumValue(
                                            "com.threerings.opengl.renderer.config.ColorizationConfig$Blend",
                                            "MULTIPLY",
                                            2)),
                            new FireCatalog.FieldValue("hue", "float", .25f),
                            new FireCatalog.FieldValue("ticks", "long", 4294967296L),
                            new FireCatalog.FieldValue(
                                    "offsets", "map", new FireCatalog.MapValue(Map.of("feet", List.of(1L, 2L))))));
            var material = new FireCatalog.DataValue(
                    "com.threerings.opengl.renderer.config.MaterialConfig",
                    List.of(new FireCatalog.FieldValue("Colorizations", "java.util.List", List.of(offsets))));
            var component = new FireCatalog.DataValue(
                    "com.threerings.opengl.model.config.CompoundConfig$ComponentModel",
                    List.of(
                            new FireCatalog.FieldValue("node", "java.lang.String", "%ROOT%"),
                            new FireCatalog.FieldValue(
                                    "model",
                                    "com.threerings.config.ConfigReference",
                                    new StarterCatalog.Model(
                                            "item/costume/test/model.dat",
                                            Map.of(
                                                    "Colorization",
                                                    ItemCatalog.PlayerColor.VALUE,
                                                    "Trail",
                                                    FireCatalog.NullValue.INSTANCE,
                                                    "Material",
                                                    new FireCatalog.ListValue(
                                                            "com.threerings.opengl.renderer.config.MaterialConfig",
                                                            List.of(material)))))));
            var costume = new ItemCatalog.Entry(
                    "Costume/Dev/Armor/Compound Test",
                    12345,
                    "ArmorCostume",
                    "m.costume",
                    0,
                    false,
                    WorldProfile.Slot.ARMOR_COSTUME,
                    false,
                    Map.of(
                            "Armor",
                            new StarterCatalog.Model(
                                    "model/compound/model.dat", Map.of("Models", List.of(component)))));
            Path compoundFile = home.resolve("compound.json");
            ItemCatalog.write(compoundFile, List.of(costume));
            var compoundCatalog = ItemCatalog.load(compoundFile);
            check(
                    compoundCatalog.entries().equals(List.of(costume)),
                    "JSON round trips nested data/list/collection/map/enum/null/float/long model graphs");
            var stored = compoundCatalog.require(costume.config());
            check(
                    stored.grantable() && stored.slot() == WorldProfile.Slot.ARMOR_COSTUME,
                    "compound-model costume is grantable once its equipment slot is bound");
            check(playerColors(stored.modelArgs()) == 2, "stock graph keeps both player colour references");
            var resolved = stored.arguments(263);
            var storedInner = (StarterCatalog.Model) field(
                    (FireCatalog.DataValue) ((List<?>) ((StarterCatalog.Model) resolved.get("Armor"))
                                    .arguments()
                                    .get("Models"))
                            .get(0),
                    "model");
            var storedOffsets = (FireCatalog.DataValue) ((List<?>) field(
                            (FireCatalog.DataValue) ((FireCatalog.ListValue)
                                            storedInner.arguments().get("Material"))
                                    .values()
                                    .get(0),
                            "Colorizations"))
                    .get(0);
            check(
                    playerColors(resolved) == 0
                            && storedInner.arguments().get("Colorization").equals(263)
                            && field(storedOffsets, "Colorization").equals(263)
                            && field(storedOffsets, "blend") instanceof FireCatalog.EnumValue blend
                            && blend.ordinal() == 2
                            && field(storedOffsets, "ticks").equals(4294967296L)
                            && field(storedOffsets, "offsets") instanceof FireCatalog.MapValue feet
                            && feet.values().get("feet").equals(List.of(1L, 2L)),
                    "player colour is substituted at every depth of the compound graph");
            check(
                    !new ItemCatalog.Entry(
                                    "Costume/Dev/Armor/Unbound",
                                    0,
                                    "ArmorCostume",
                                    "m.costume2",
                                    0,
                                    false,
                                    WorldProfile.Slot.ARMOR_COSTUME,
                                    false,
                                    Map.of())
                            .grantable(),
                    "costume without a native identity or model arguments stays unbound");
            System.out.println(
                    "PASS: item catalogue round trip, typed models/colors, compound costume graphs, search, multiword commands, unsupported/invalid references and duplicate/version rejection");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }

    private static Object field(FireCatalog.DataValue value, String name) {
        return value.fields().stream()
                .filter(f -> f.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing field " + name))
                .value();
    }

    private static int playerColors(Object value) {
        if (value == ItemCatalog.PlayerColor.VALUE) return 1;
        if (value instanceof StarterCatalog.Model m) return playerColors(m.arguments());
        if (value instanceof FireCatalog.DataValue d)
            return d.fields().stream().mapToInt(f -> playerColors(f.value())).sum();
        if (value instanceof FireCatalog.ListValue l)
            return l.values().stream().mapToInt(ItemCatalogTest::playerColors).sum();
        if (value instanceof FireCatalog.MapValue m)
            return m.values().values().stream()
                    .mapToInt(ItemCatalogTest::playerColors)
                    .sum();
        if (value instanceof Map<?, ?> m)
            return m.values().stream().mapToInt(ItemCatalogTest::playerColors).sum();
        if (value instanceof Iterable<?> i) {
            int total = 0;
            for (Object element : i) total += playerColors(element);
            return total;
        }
        return 0;
    }
}
