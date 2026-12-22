package org.tortodrone.web;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.AccountStore;
import org.tortodrone.character.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;
import org.tortodrone.core.Yaml;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.town.TownCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.CollisionMap;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.WeaponCatalog;
import org.tortodrone.resources.ItemYaml;
import org.tortodrone.server.ServerControl;
import org.tortodrone.server.ServerLog;
import org.tortodrone.storage.Database;
import org.tortodrone.world.SceneWeapons;

/**
 * Policy for the pinned records the installed client cannot resolve.
 *
 * <p>They stay in the item, combat, progression and fire catalogs so the catalogue digest and the
 * migration history hold, but they are reference data only: nothing lists them, nothing grants or
 * equips them, and no live weapon borrows their reconstructed shot graph. The custom
 * forward-only Diskgun saw (one disk, two-enemy pierce, full pierce when charged) was an invented
 * mechanic, not the stock game, so it is gone and the stock handguns fire exactly as authored.
 */
public final class LegacyItemPolicyTest {
    private static final List<String> PINNED = List.of(
            "Weapon/Handgun/Celestial Orbitgun (OLD)",
            "Weapon/Handgun/Fiery Diskgun",
            "Weapon/Handgun/Overcharged Mixmaster (OLD)",
            "Weapon/Handgun/Static Diskgun",
            "Weapon/Sword/Amputator (Calibur)");
    private static final String ORBITGUN = "Weapon/Handgun/Celestial Orbitgun",
            MIXER_DISK = "Bullet/Handgun/Diskgun/Parts/Mixer (Orbital Bullet)",
            DISKGUN_CARRIER = "Bullet/Handgun/Parts/Mixer/Parts/Mixer (Core Bullet)";

    public static void main(String[] args) throws Exception {
        var content = ItemYaml.read(Path.of("content/items"), WeaponCatalog.STOCK_DODGE_COOLDOWN_MS);
        var items = content.items();
        var fires = FireCatalog.load(org.tortodrone.support.ContentFixture.path("combat/fires.json"));
        var legacy = legacy();
        pinnedRecordsStillParse(items, content.weapons(), fires, legacy);
        catalogueDigestHolds(items);
        noLiveWeaponBorrowsAnotherGraph(fires);
        stockHandgunsFireAsAuthored(fires);
        webUiListsAndGrantsNothing(items, legacy);
        System.out.println("PASS: the recorded legacy records still load and stay digest-stable, nothing lists or"
                + " grants them, and every live handgun fires its own authored graph");
    }

    private static List<String> legacy() throws IOException {
        var result = new ArrayList<String>();
        for (String line : Files.readAllLines(Path.of("content/_internal/provenance/legacy-items.txt"))) {
            String entry = line.trim();
            if (!entry.isEmpty() && !entry.startsWith("#")) result.add(entry);
        }
        return List.copyOf(result);
    }

    /** The reference records keep their bindings and their reconstructed weapon/fire definitions. */
    private static void pinnedRecordsStillParse(
            ItemCatalog items, WeaponCatalog weapons, FireCatalog fires, List<String> legacy) throws IOException {
        check(items.legacyConfigs().equals(new TreeSet<>(legacy)), "exactly the recorded legacy configs are flagged");
        for (String config : legacy) {
            var entry = items.find(config);
            check(entry != null && items.legacy(entry), "reference record still loads: " + config);
        }
        for (String config : PINNED) {
            var entry = items.find(config);
            check(entry.stockId() != 0 && entry.slot() != null, "reference record keeps its pinned binding: " + config);
            check(weapons.find(config) != null, "reference record keeps its pinned weapon controls: " + config);
            for (int activity : List.of(KnightCombat.INCOMPLETE, KnightCombat.CHARGED, KnightCombat.NORMAL))
                check(
                        fires.find(config, activity) != null,
                        "reference record keeps its pinned fire graph: " + config + "/" + activity);
        }
        check(
                weapons.find(ORBITGUN) != null && !items.legacy(items.find(ORBITGUN)),
                "the live Orbitgun stays live content");
    }

    /** Adding the marker must not move the published catalogue one byte, or migration history breaks. */
    private static void catalogueDigestHolds(ItemCatalog items) throws Exception {
        var golden = Yaml.map(
                Json.parseCatalog(Files.readString(Path.of("content/_internal/provenance/catalog-baseline.json"))),
                "catalog baseline");
        Path root = Files.createTempDirectory("tortodrone-legacy-policy-");
        try {
            ItemCatalog.write(root.resolve("items.json"), items.entries());
            check(
                    ContentFiles.digest(root.resolve("items.json")).equals(golden.get("items")),
                    "the reference-only marker leaves the pinned catalogue digest unchanged");
        } finally {
            try (var walk = Files.walk(root)) {
                for (var path : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    /** The retired deviation remapped and re-shaped other weapons' graphs; nothing may do that now. */
    private static void noLiveWeaponBorrowsAnotherGraph(FireCatalog fires) {
        for (var entry : fires.entries())
            check(
                    fires.find(entry.weaponConfig(), entry.activity()) == entry,
                    "a weapon resolves only its own authored graph: " + entry.weaponConfig() + "/" + entry.activity());
    }

    /** A live handgun fires the two-disk volley its own graph authors; the reference record does not borrow it. */
    private static void stockHandgunsFireAsAuthored(FireCatalog fires) throws Exception {
        var volley = spawnedDisks(fires, ORBITGUN, KnightCombat.NORMAL);
        check(
                volley.equals(List.of(MIXER_DISK, MIXER_DISK)),
                "the stock Orbitgun spawns its authored two-disk volley: " + volley);
        var reference = spawnedDisks(fires, "Weapon/Handgun/Fiery Diskgun", KnightCombat.NORMAL);
        check(
                reference.contains(DISKGUN_CARRIER) && !reference.contains(MIXER_DISK),
                "the reference Diskgun fires its own stock carrier instead of the live Mixer-disk graph: " + reference);
        // The retired deviation collapsed MultiSpawnPrespawned to its first child; the authored
        // charge graph is four disks, and the interpreter no longer rewrites it.
        var charged = new ArrayList<String>();
        for (var ref : fires.find(ORBITGUN, KnightCombat.CHARGED).fireRefs()) authoredActors(ref.action(), charged);
        check(
                charged.size() == 4 && charged.stream().allMatch(name -> name.startsWith(MIXER_DISK + " (Charged)")),
                "the stock Orbitgun charge authors its four-disk volley: " + charged);
    }

    /** Actor configs an authored fire graph spawns, in graph order. */
    private static void authoredActors(FireCatalog.Action action, List<String> out) {
        if (action == null) return;
        if (action.actor() != null) out.add(action.actor().config().name());
        for (var child : action.children()) authoredActors(child, out);
    }

    /** Actor configs a weapon's authored shot graph spawns on the first advance. */
    private static List<String> spawnedDisks(FireCatalog fires, String config, int activity) throws Exception {
        var weapons = new SceneWeapons(openFloor());
        weapons.catalog(fires);
        var model = new org.tortodrone.core.character.StarterCatalog.Model("Fixture", Map.of());
        var owner = new ActorState(10, 1001, "Fixture", 0, 100, 0, 0, 0, 0, 0, activity, 100, model);
        weapons.attack(10, new KnightCombat.AttackStart(config, activity, 100, 0, 1000));
        weapons.advance(101, List.of(owner));
        return weapons.actors().stream().map(a -> a.config().name()).toList();
    }

    private static CollisionMap openFloor() {
        return new CollisionMap() {
            public boolean walkable(float x, float y) {
                return true;
            }

            public boolean walkableSegment(float fromX, float fromY, float toX, float toY) {
                return true;
            }
        };
    }

    /** No WebUI route lists a reference record, and no grant or equip route accepts one. */
    private static void webUiListsAndGrantsNothing(ItemCatalog items, List<String> legacy) throws Exception {
        var root = Files.createTempDirectory("tortodrone-legacy-web-");
        var data = root.resolve("data");
        try (var accounts = new AccountStore(data, false, items, TownCatalog.empty());
                var log = new ServerLog(data.resolve("logs"));
                var service = new AdminService(
                        accounts, new ServerControl("fixture", data), log, root, null, root.resolve("config"), data)) {
            check(
                    service.read(
                                            "catalogue",
                                            new AdminService.Input(
                                                    Map.of("search", "Diskgun", "grantable", "true", "size", "100")))
                                    instanceof AdminViews.ItemPage grantable
                            && grantable.entries().stream().noneMatch(e -> legacy.contains(e.config())),
                    "the WebUI grant picker offers no reference record");
            var listed = (AdminViews.ItemPage)
                    service.read("catalogue", new AdminService.Input(Map.of("search", "Diskgun", "size", "100")));
            check(
                    listed.entries().stream().noneMatch(e -> legacy.contains(e.config())),
                    "the WebUI catalogue lists no reference record: "
                            + listed.entries().stream()
                                    .map(AdminViews.Item::config)
                                    .toList());
            var slotted = (AdminViews.ItemPage) service.read(
                    "catalogue", new AdminService.Input(Map.of("slot", "7", "search", "Diskgun", "grantable", "true")));
            check(slotted.total() == 0, "a handgun grant form offers no reference record: " + slotted.total());
            var searched = (List<?>) service.read("items", new AdminService.Input(Map.of("search", "Diskgun")));
            check(
                    !searched.isEmpty()
                            && searched.stream()
                                    .map(row -> String.valueOf(((Map<?, ?>) row).get("config")))
                                    .noneMatch(legacy::contains),
                    "the WebUI item search returns no reference record: " + searched.size() + " rows");
            for (String config : legacy) {
                var page = (AdminViews.ItemPage)
                        service.read("catalogue", new AdminService.Input(Map.of("search", config, "size", "100")));
                check(
                        page.entries().stream().noneMatch(e -> e.config().equals(config)),
                        "the WebUI catalogue lists no legacy record: " + config);
                var detail = (AdminViews.Item) service.read("item", new AdminService.Input(Map.of("config", config)));
                check(
                        !detail.grantable() && detail.reason().equals(ItemCatalog.LEGACY_REFUSAL),
                        "a reference record stays inspectable but never reads as grantable: " + config);
                refused(
                        () -> accounts.grantItems("Fixture", "Legacy-Knight", config, 1, -1, -1),
                        "no admin grant reaches " + config);
            }

            accounts.create("Fixture", "fixture-password".toCharArray(), false);
            int account = accounts.list().getFirst().id();
            var db = new Database(data, false);
            try {
                new CharacterStore(db, account, "Fixture", items)
                        .create(new Knight(
                                0,
                                "Legacy-Knight",
                                "Gear/Helm/Spiral Sallet (Blue)",
                                "Gear/Armor/Spiral Culet (Blue)",
                                null,
                                null,
                                "Blue",
                                1,
                                2,
                                0,
                                0));
            } finally {
                db.close();
            }
            var profile = accounts.worldProfile("Fixture", "Legacy-Knight");
            for (String config : PINNED) {
                var grant = new LinkedHashMap<String, String>();
                grant.put("confirmation", "item-grant");
                grant.put("username", "Fixture");
                grant.put("knight", "Legacy-Knight");
                grant.put("config", config);
                grant.put("quantity", "1");
                grant.put("accountId", "" + account);
                grant.put("worldId", "" + profile.worldId());
                grant.put("level", "0");
                grant.put("heat", "0");
                grant.put("bound", "false");
                grant.put("expireDays", "0");
                refused(
                        () -> service.write("item-grant", new AdminService.Input(grant)),
                        "the WebUI grant route refuses " + config);
                var equip = new LinkedHashMap<String, String>();
                equip.put("confirmation", "equipment");
                equip.put("username", "Fixture");
                equip.put("knight", "Legacy-Knight");
                equip.put("accountId", "" + account);
                equip.put("worldId", "" + profile.worldId());
                equip.put("revision", "" + profile.revision());
                equip.put("itemId", "0");
                equip.put("slot", "" + items.find(config).slot().initialIndex());
                equip.put("grant", config);
                refused(
                        () -> service.write("equipment", new AdminService.Input(equip)),
                        "the WebUI grant-and-equip route refuses " + config);
            }
            check(
                    accounts.worldProfile("Fixture", "Legacy-Knight").equals(profile),
                    "every refused legacy grant and equip leaves the knight untouched");
        } finally {
            try (var walk = Files.walk(root)) {
                for (var path : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void refused(Action action, String what) throws Exception {
        try {
            action.run();
            throw new AssertionError("Legacy action was accepted: " + what);
        } catch (IOException expected) {
            check(
                    expected.getMessage().startsWith(ItemCatalog.LEGACY_REFUSAL),
                    what + " reports the fixed refusal: " + expected.getMessage());
        }
    }

    interface Action {
        void run() throws Exception;
    }
}
