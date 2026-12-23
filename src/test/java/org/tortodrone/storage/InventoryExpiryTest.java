package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.SlotUpgrades;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.town.TownCatalog;
import org.tortodrone.resources.*;

/** Timed box prizes retain their absolute deadline through persistence and ownership changes. */
public final class InventoryExpiryTest {
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-box-expiry-");
        try {
            var items = ItemYaml.load(Path.of("content/items"));
            var db = new Database(home, true);
            int a = db.create("ExpireAlice", new Passwords.Protection(new byte[16], new byte[32]), false),
                    b = db.create("ExpireBob", new Passwords.Protection(new byte[16], new byte[32]), false);
            new CharacterStore(db, a, "ExpireAlice", items).create(knight("Expire-Alice"));
            new CharacterStore(db, b, "ExpireBob", items).create(knight("Expire-Bob"));
            var d = items.require("gremlin_disguise");
            String scythe = items.require("untimely_scythe").config();
            var representations = items.entries().stream()
                    .filter(e -> e.expireDays() > 0
                            || e.variant() == ItemCatalog.Variant.FURNITURE_ITEM
                            || e.config().equals(scythe))
                    .toList();
            Path roundtrip = home.resolve("catalog.json");
            ItemCatalog.write(roundtrip, representations);
            check(
                    new HashSet<>(ItemCatalog.load(roundtrip).entries()).equals(new HashSet<>(representations)),
                    "duration, furniture variant and custom color arguments survive catalog round trip");
            upgrades(db, a, items);
            bonuses(db, a, b, items);
            var stackEntry = items.require("Material/Brimstone");
            var stackOwner = db.grantItems(
                    "ExpireAlice",
                    "Expire-Alice",
                    -1,
                    -1,
                    stackEntry,
                    7,
                    -1,
                    -1,
                    ItemModifiers.NONE,
                    TownCatalog.empty(),
                    false,
                    1);
            var stack = find(stackOwner, stackEntry.config());
            db.trade(stackOwner, 1, Map.of(stack.id(), 3), 0, 0, db.worldProfile(b, 1, 1), 1, Map.of(), 0, 0, items);
            check(
                    find(db.worldProfile(b, 1, 1), stackEntry.config())
                            .expiresAt()
                            .equals(stack.expiresAt()),
                    "partial timed-stack trade preserves the absolute deadline");
            long before = System.currentTimeMillis();
            db.grantItems("ExpireAlice", "Expire-Alice", -1, -1, d, 1, -1, -1);
            var first = db.worldProfile(a, 1, 1);
            var costume = find(first, d.config());
            Long deadline = costume.expiresAt();
            check(
                    d.expireDays() == 30
                            && deadline != null
                            && deadline >= before + 30L * 86_400_000L
                            && deadline <= System.currentTimeMillis() + 30L * 86_400_000L,
                    "native 30-day deadline begins at grant");
            check(new Database(home, false).worldProfile(a, 1, 1).equals(first), "deadline survives database reopen");
            db.trade(first, 1, Map.of(costume.id(), 1), 0, 0, db.worldProfile(b, 1, 1), 1, Map.of(), 0, 0, items);
            var received = db.worldProfile(b, 1, 1);
            check(
                    find(received, d.config()).expiresAt().equals(deadline),
                    "trade preserves exact deadline and instance");
            check(
                    TownMail.decode(TownMail.encode(costume)).expiresAt().equals(deadline),
                    "escrow/mail encoding retains deadline");
            String paper = "Upgrade/Wrapping Paper/Checker Wrapping (Blue)";
            db.grantItems("ExpireBob", "Expire-Bob", -1, -1, items.require(paper), 1, -1, -1);
            var town = new TownStore(
                    db, items, TownCatalog.load(org.tortodrone.support.ContentFixture.path("town/catalog.json")));
            var p = db.worldProfile(b, 1, 1);
            var wrapped = town.wrap(b, 1, 1, find(p, paper).id(), Map.of(costume.id(), 1), "Timed prize", "Blue")
                    .profile();
            var gift = wrapped.items().stream()
                    .filter(i -> i.gift() != null)
                    .findFirst()
                    .orElseThrow();
            check(gift.gift().contents().getFirst().expiresAt().equals(deadline), "gift retains original deadline");
            var unwrapped = town.unwrap(b, 1, 1, gift.id()).profile();
            var restored = find(unwrapped, d.config());
            check(restored.expiresAt().equals(deadline), "unwrap does not restart timer");
            long expired = System.currentTimeMillis() - 1;
            db.write(c -> {
                InventoryExpiry.save(c, restored.id(), expired);
                TownLedger.touch(c, unwrapped.worldId());
                return null;
            });
            try {
                db.write(c -> {
                    InventoryExpiry.prune(c, System.currentTimeMillis());
                    throw new IOException("injected rollback");
                });
                throw new AssertionError("rollback expected");
            } catch (IOException expected) {
            }
            check(itemRows(db, restored.id()) == 1, "failed transaction rolls back expiration deletion");
            db.write(c -> null);
            check(itemRows(db, restored.id()) == 1, "ordinary writes no longer run the global expiry sweep");
            db.sweepExpired();
            check(itemRows(db, restored.id()) == 0, "the scheduled sweep reclaims the expired item");
            var after = db.worldProfile(b, 1, 1);
            check(
                    after.items().stream().noneMatch(i -> i.id() == restored.id())
                            && after.revision() > unwrapped.revision(),
                    "expiry advances the revision the observer polls");
            check(
                    new Database(home, false).worldProfile(b, 1, 1).equals(after),
                    "expired item remains absent after restart");
            System.out.println(
                    "PASS: native timed prize deadlines, reconnect/restart, trade, escrow, gift, rollback and revision-based expiration publication");
        } finally {
            org.tortodrone.support.ContentFixture.delete(home);
        }
    }

    private static void upgrades(Database db, int account, ItemCatalog items) throws Exception {
        var town = new TownStore(db, items, TownCatalog.empty());
        String weapon = "Upgrade/Weapon Slot", trinket = "Upgrade/Trinket Slot (2 days)";
        db.grantItems("ExpireAlice", "Expire-Alice", -1, -1, items.require(weapon), 3, -1, -1);
        db.grantItems("ExpireAlice", "Expire-Alice", -1, -1, items.require(trinket), 1, -1, -1);
        var p = db.worldProfile(account, 1, 1);
        var upgrades = p.items().stream().filter(i -> i.config().equals(weapon)).toList();
        check(upgrades.stream().allMatch(i -> i.expiresAt() == null), "unused upgrades do not expire in the bag");
        try {
            town.activateUpgrade(2, 1, 1, upgrades.get(0).id());
            throw new AssertionError("foreign upgrade activated");
        } catch (IOException expected) {
        }
        try {
            town.activateUpgrade(account, 1, 999, upgrades.get(0).id());
            throw new AssertionError("stale auth activated upgrade");
        } catch (IOException expected) {
        }
        db.write(c -> {
            try (var st = c.createStatement()) {
                org.tortodrone.support.TestTriggers.create(
                        c,
                        "CREATE TRIGGER reject_activation BEFORE UPDATE OF bound ON inventory_items BEGIN SELECT RAISE(ABORT,'test'); END");
            }
            return null;
        });
        try {
            town.activateUpgrade(account, 1, 1, upgrades.get(0).id());
            throw new AssertionError("injected activation failure ignored");
        } catch (IOException expected) {
        }
        check(db.worldProfile(account, 1, 1).equals(p), "failed activation rolls back binding, deadline and revision");
        db.write(c -> {
            try (var st = c.createStatement()) {
                org.tortodrone.support.TestTriggers.drop(c, "reject_activation");
            }
            return null;
        });
        var active = town.activateUpgrade(account, 1, 1, upgrades.get(0).id()).profile();
        check(
                SlotUpgrades.weapons(active) == 3 && find(active, weapon).bound(),
                "activation binds and unlocks one weapon slot");
        long deadline = find(active, weapon).expiresAt();
        var extended = town.extendUpgrade(
                        account, 1, 1, upgrades.get(0).id(), upgrades.get(1).id())
                .profile();
        check(
                find(extended, weapon).expiresAt() == deadline + 30L * 86_400_000L
                        && SlotUpgrades.weapons(extended) == 3,
                "extension consumes a ticket and preserves active identity");
        try {
            town.extendUpgrade(
                    account, 1, 1, upgrades.get(0).id(), upgrades.get(0).id());
            throw new AssertionError("self extension accepted");
        } catch (IOException expected) {
        }
        check(db.worldProfile(account, 1, 1).equals(extended), "rejected extension rolls back");
        var extra = extended.items().stream()
                .filter(i -> i.slot().weapon())
                .findFirst()
                .orElseThrow();
        var equipped = db.equip(account, 1, 1, extra.id(), 8);
        check(
                equipped.equipment()[8] == extra.id()
                        && db.worldProfile(account, 1, 1).equipment()[8] == extra.id(),
                "bonus slot persists without a schema migration");
        try {
            db.equip(account, 1, 1, extra.id(), 9);
            throw new AssertionError("locked fourth slot accepted");
        } catch (IOException expected) {
        }
        var ticket = find(equipped, trinket);
        var withTrinket = town.activateUpgrade(account, 1, 1, ticket.id()).profile();
        check(
                SlotUpgrades.trinkets(withTrinket) == 1
                        && find(withTrinket, trinket).expiresAt() > System.currentTimeMillis() + 86_400_000L,
                "native two-day trinket upgrade starts on use");
        db.write(c -> {
            InventoryExpiry.save(c, upgrades.get(0).id(), System.currentTimeMillis() - 1);
            InventoryExpiry.save(c, ticket.id(), System.currentTimeMillis() - 1);
            return null;
        });
        db.worldStates();
        var expired = db.worldProfile(account, 1, 1);
        check(
                SlotUpgrades.weapons(expired) == 2
                        && SlotUpgrades.trinkets(expired) == 0
                        && expired.equipment()[8] == 0,
                "expiry removes slot bonuses and unequips extra weapon");
        check(
                expired.items().stream().anyMatch(i -> i.id() == extra.id() && i.equippedSlot() == null),
                "slot expiry preserves the weapon in inventory");
    }

    private static WorldProfile.Item find(WorldProfile p, String config) {
        return p.items().stream()
                .filter(i -> i.config().equals(config))
                .findFirst()
                .orElseThrow();
    }

    private static int itemRows(Database db, long id) throws IOException {
        return db.read(c -> {
            try (var s = c.prepareStatement("SELECT count(*) FROM inventory_items WHERE item_id=?")) {
                s.setLong(1, id);
                try (var r = s.executeQuery()) {
                    r.next();
                    return r.getInt(1);
                }
            }
        });
    }

    private static void bonuses(Database db, int account, int other, ItemCatalog items) throws Exception {
        var rules = TownCatalog.load(org.tortodrone.support.ContentFixture.path("town/catalog.json"));
        var town = new TownStore(db, items, rules);
        for (String config : List.of("Upgrade/Heat Bonus", "Upgrade/Coin Bonus")) {
            var granted = db.grantItems("ExpireAlice", "Expire-Alice", -1, -1, items.require(config), 1, -1, -1);
            town.activateUpgrade(account, 1, 1, find(granted, config).id());
        }
        var active = db.worldProfile(account, 1, 1);
        check(
                SlotUpgrades.heatBonusActive(active) && SlotUpgrades.pvpTokenBonus(active) == 1,
                "timed bonuses activate together");
        try {
            db.trade(
                    active,
                    1,
                    Map.of(find(active, "Upgrade/Heat Bonus").id(), 1),
                    0,
                    0,
                    db.worldProfile(other, 1, 1),
                    1,
                    Map.of(),
                    0,
                    0,
                    items);
            throw new AssertionError("active bonus traded");
        } catch (IOException expected) {
        }
        var eligible = active.items().stream()
                .filter(i ->
                        i.equippedSlot() != null && Set.of(0, 1, 2, 6, 7, 8, 9).contains(i.equippedSlot()))
                .filter(i -> {
                    var gear = rules.gear().gear(i.config());
                    return gear != null && !gear.maximum(i.level()) && i.heatProgress() < 1;
                })
                .toList();
        check(!eligible.isEmpty(), "heat bonus fixture has equipped gear");
        var heated = town.addHeat(account, 1, 1, 1).profile();
        for (var item : eligible) {
            var actual = heated.items().stream()
                    .filter(i -> i.id() == item.id())
                    .findFirst()
                    .orElseThrow();
            check(
                    actual.heatProgress()
                            == rules.gear()
                                    .gear(item.config())
                                    .addHeat(item.level(), item.heatProgress(), 2f / eligible.size()),
                    "heat amplifier doubles the split award");
        }
        db.write(c -> {
            InventoryExpiry.save(c, find(active, "Upgrade/Heat Bonus").id(), System.currentTimeMillis() - 1);
            InventoryExpiry.save(c, find(active, "Upgrade/Coin Bonus").id(), System.currentTimeMillis() - 1);
            return null;
        });
        db.worldStates();
        var expired = db.worldProfile(account, 1, 1);
        check(
                !SlotUpgrades.heatBonusActive(expired)
                        && SlotUpgrades.pvpTokenBonus(expired) == 0
                        && expired.revision() > heated.revision(),
                "expiry clears both bonuses and publishes a revision");
    }

    private static Knight knight(String name) {
        return new Knight(
                0,
                name,
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0);
    }
}
