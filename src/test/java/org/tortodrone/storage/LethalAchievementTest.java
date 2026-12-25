package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.NativeAchievements;
import org.tortodrone.core.town.TownCatalog;

/** The stock {@code Instant/Lethal Damage} use action also unlocks the hidden
 *  {@code CASINO_WHAMMIE} receipt, which has no qualifying predicate of its own. */
public final class LethalAchievementTest {
    private static final String LETHAL = "Instant/Lethal Damage";
    private static final String WHAMMIE = "CASINO_WHAMMIE";

    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-lethal-achievement-");
        try {
            var items = ItemCatalog.load(org.tortodrone.support.ContentFixture.path("items/catalog.json"));
            var db = new Database(home, true);
            var password = new Passwords.Protection(new byte[16], new byte[32]);
            int account = db.create("LethalOwner", password, false);
            int plain = db.create("LethalPlain", password, false);
            for (var owner :
                    Map.of(account, "LethalOwner", plain, "LethalPlain").entrySet())
                new CharacterStore(db, owner.getKey(), owner.getValue(), items).create(knight(owner.getValue()));
            var owner = new CharacterStore(db, account, "LethalOwner", items);
            var plainStore = new CharacterStore(db, plain, "LethalPlain", items);
            var knight = owner.roster().getFirst();
            var plainKnight = plainStore.roster().getFirst();
            var town = new TownStore(db, items, TownCatalog.empty());
            db.grantItems("LethalOwner", knight.name(), -1, -1, items.require(LETHAL), 2, -1, -1);
            db.grantItems("LethalPlain", plainKnight.name(), -1, -1, items.require(LETHAL), 1, -1, -1);
            int receipt = NativeAchievements.ordinal(WHAMMIE);

            var before = owner.worldProfile(knight.name(), 1);
            long item = before.items().stream()
                    .filter(i -> i.config().equals(LETHAL))
                    .findFirst()
                    .orElseThrow()
                    .id();
            check(!before.achievements().unlocked().containsKey(receipt), "the hidden receipt starts locked");

            var first = town.useItem(account, knight.id(), 1, before.revision(), item, WHAMMIE)
                    .profile();
            long at = first.achievements().unlocked().getOrDefault(receipt, 0L);
            check(at >= 1, "using Lethal Damage unlocks its native hidden achievement");
            check(
                    first.items().stream()
                                    .filter(i -> i.config().equals(LETHAL))
                                    .mapToInt(i -> i.count())
                                    .sum()
                            == 1,
                    "the use still consumes exactly one Lethal Damage");

            long next = first.items().stream()
                    .filter(i -> i.config().equals(LETHAL))
                    .findFirst()
                    .orElseThrow()
                    .id();
            var second = town.useItem(account, knight.id(), 1, first.revision(), next, WHAMMIE)
                    .profile();
            check(
                    second.achievements().unlocked().get(receipt) == at,
                    "a second use never replaces the original unlock timestamp");
            check(
                    second.items().stream().noneMatch(i -> i.config().equals(LETHAL)),
                    "the second use consumes the last Lethal Damage");

            var plainBefore = plainStore.worldProfile(plainKnight.name(), 1);
            long plainItem = plainBefore.items().stream()
                    .filter(i -> i.config().equals(LETHAL))
                    .findFirst()
                    .orElseThrow()
                    .id();
            var plainAfter = town.useItem(plain, plainKnight.id(), 1, plainBefore.revision(), plainItem, null)
                    .profile();
            check(
                    !plainAfter.achievements().unlocked().containsKey(receipt),
                    "an item use without the stock achievement step unlocks nothing");

            db.grantItems("LethalOwner", knight.name(), -1, -1, items.require(LETHAL), 1, -1, -1);
            var current = owner.worldProfile(knight.name(), 1);
            long retry = current.items().stream()
                    .filter(i -> i.config().equals(LETHAL))
                    .findFirst()
                    .orElseThrow()
                    .id();
            refused(() -> town.useItem(account, knight.id(), 1, current.revision(), retry, "NOT_AN_ACHIEVEMENT"));
            check(
                    owner.worldProfile(knight.name(), 1).equals(current),
                    "an unknown achievement name rolls the consumption back untouched");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("PASS: Lethal Damage unlocks CASINO_WHAMMIE once and commits with its consumption");
    }

    private static Knight knight(String name) {
        return new Knight(
                0,
                name + "-Knight",
                "Gear/Helm/Spiral Round Helm (Red)",
                "Gear/Armor/Spiral Flak Jacket (Red)",
                "Helm/Top/Headband/Headband",
                "Helm/Back/Plume/Plume",
                "Red",
                7,
                4,
                29,
                0);
    }

    private static void refused(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("expected the operation to be refused");
        } catch (IOException expected) {
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Exception;
    }
}
