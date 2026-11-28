package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;

/**
 * The pinned catalog definitions the installed client cannot resolve stay as reference data.
 * The list is recorded once by {@code scripts/compat/ItemGapProbe} against the real client and
 * must not grow silently: adding an entry here is a deliberate, reviewed decision.
 *
 * <p>Every recorded config also carries the {@code legacy: reference-only} marker in
 * administrator content, so the catalog — not this paragraph and not a reader's memory — is
 * what hides and refuses them.
 */
public final class LegacyItemGapTest {
    private LegacyItemGapTest() {}

    public static void main(String[] args) throws Exception {
        var recorded = Files.readAllLines(Path.of("content/_internal/provenance/legacy-items.txt"));
        var legacy = new TreeSet<String>();
        for (String line : recorded) {
            String entry = line.trim();
            if (!entry.isEmpty() && !entry.startsWith("#")) legacy.add(entry);
        }
        check(
                legacy.equals(new TreeSet<>(List.of(
                        "Weapon/Handgun/Celestial Orbitgun (OLD)",
                        "Weapon/Handgun/Fiery Diskgun",
                        "Weapon/Handgun/Overcharged Mixmaster (OLD)",
                        "Weapon/Handgun/Static Diskgun",
                        "Weapon/Sword/Amputator (Calibur)"))),
                "the recorded legacy set is exactly the audited five; a new gap needs a re-probe and review");
        String bindings = Files.readString(Path.of("content/_internal/item-bindings.json"));
        for (String config : legacy)
            check(bindings.contains("\"" + config + "\""), "legacy definition stays pinned in the catalog: " + config);
        for (String live : List.of(
                "Weapon/Handgun/Celestial Orbitgun", "Weapon/Handgun/Overcharged Mixmaster", "Weapon/Sword/Amputator"))
            check(!legacy.contains(live), "the live definition is not misfiled as legacy: " + live);
        var catalog = ItemYaml.load(Path.of("content/items"));
        check(
                catalog.legacyConfigs().equals(legacy),
                "administrator content marks exactly the recorded configs reference-only: " + catalog.legacyConfigs());
        for (String config : legacy) {
            var entry = catalog.find(config);
            check(entry != null && catalog.legacy(entry), "recorded legacy config is flagged in content: " + config);
            check(
                    catalog.search(config).isEmpty()
                            && catalog.page(config, null, 1, 5).total() == 0,
                    "a reference-only record is listed nowhere: " + config);
            try {
                catalog.require(config);
                throw new AssertionError("legacy grant accepted: " + config);
            } catch (java.io.IOException expected) {
                check(
                        expected.getMessage().startsWith(org.tortodrone.core.character.ItemCatalog.LEGACY_REFUSAL),
                        "the legacy refusal is the fixed message: " + expected.getMessage());
            }
            check(
                    catalog.inspect(config).config().equals(config),
                    "a reference-only record stays inspectable by its exact config: " + config);
        }
        check(
                catalog.entries().stream().anyMatch(e -> e.config().equals("Weapon/Handgun/Celestial Orbitgun")),
                "the live Orbitgun stays in the catalog beside its OLD reference record");
        System.out.println("PASS: legacy item records are the audited set, stay pinned, are flagged reference-only,"
                + " are listed nowhere, refuse grants with one message and still resolve for inspection");
    }
}
