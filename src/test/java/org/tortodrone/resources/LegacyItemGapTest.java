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
                        "Costume/Armor/(Dev) ModelTester",
                        "Costume/Helm/(Dev) ModelTester",
                        "Furni/Feature/Knight Statue, Medium",
                        "Gear/Armor/(Dev) ModelTester",
                        "Gear/Armor/(Dev) Nobody",
                        "Gear/Helm/(Dev) ModelTester",
                        "Gear/Helm/(Dev) Nobody",
                        "Gear/Helm/(Dev) Snipe",
                        "Gear/Helm/Test/Base",
                        "Gear/Helm/Test/Def 100",
                        "Gear/Helm/Test/Def 150",
                        "Gear/Helm/Test/Def 50",
                        "Gear/Helm/Test/Sword Plus",
                        "Gear/Shield/(Dev) Deadzone",
                        "Gear/Shield/(Dev) ModelTester",
                        "Gear/Shield/(Dev) Nuke-Pave",
                        "Gear/Shield/(Dev) OOO Crest",
                        "Gear/Shield/(Dev) Shield Bracelet",
                        "Gear/Shield/(Dev) Translocator",
                        "Gear/Shield/(TEST) Shield Bash/Aegis, Shield Bash",
                        "Gear/Shield/(TEST) Shield Bash/Defender, Shield Bash",
                        "Gear/Shield/(TEST) Shield Bash/Great Defender, Shield Bash",
                        "Gear/Shield/(TEST) Shield Bash/Mighty Defender, Shield Bash",
                        "Gear/Shield/(TEST) Shield Bash/Proto Shield, Shield Bash",
                        "Gear/Trinket/(Dev) EasyMode",
                        "Pickup/Capsule/Buffs/Test/Attack Up",
                        "Pickup/Capsule/Buffs/Test/Attack Up, Super",
                        "Pickup/Capsule/Buffs/Test/Attack Up, Ultra",
                        "Pickup/Capsule/Buffs/Test/Defense Up",
                        "Pickup/Capsule/Buffs/Test/Defense Up, Super",
                        "Pickup/Capsule/Buffs/Test/Defense Up, Ultra",
                        "Pickup/Capsule/Buffs/Test/Speed Up",
                        "Pickup/Capsule/Buffs/Test/Speed Up, Super",
                        "Pickup/Capsule/Buffs/Test/Speed Up, Ultra",
                        "Pickup/Capsule/Test/Cloak",
                        "Pickup/Capsule/Test/Curse",
                        "Pickup/Capsule/Test/Fire",
                        "Pickup/Capsule/Test/Freeze",
                        "Pickup/Capsule/Test/Poison",
                        "Pickup/Capsule/Test/Sleep",
                        "Pickup/Capsule/Test/Stun",
                        "Story/Test",
                        "Story/Test 2",
                        "Weapon/Handgun/Celestial Orbitgun (OLD)",
                        "Weapon/Handgun/Fiery Diskgun",
                        "Weapon/Handgun/Overcharged Mixmaster (OLD)",
                        "Weapon/Handgun/Static Diskgun",
                        "Weapon/Sword/Amputator (Calibur)",
                        "Weapon/Sword/Ideal Sword 0",
                        "Weapon/Sword/Ideal Sword 0 (SHD)",
                        "Weapon/Sword/Ideal Sword 1",
                        "Weapon/Sword/Ideal Sword 2",
                        "Weapon/Sword/Ideal Sword 3",
                        "Weapon/Sword/Ideal Sword 4",
                        "Weapon/Sword/Ideal Sword 5",
                        "Weapon/Sword/_Frost Sword"))),
                "the recorded legacy set is the audited client-update gap; a new gap needs a re-probe and review");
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
