package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;

/**
 * The pinned catalog definitions the installed client cannot resolve stay as reference data.
 * The list is recorded once by {@code scripts/compat/ItemGapProbe} against the real client and
 * must not grow silently: adding an entry here is a deliberate, reviewed decision.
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
        System.out.println(
                "PASS: legacy item records are the audited set, stay pinned, and never shadow a live definition");
    }
}
