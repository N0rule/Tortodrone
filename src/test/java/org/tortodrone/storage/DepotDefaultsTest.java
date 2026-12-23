package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.List;
import org.tortodrone.resources.ContentManager;
import org.tortodrone.support.ContentFixture;

/** The shipped Depot is a plain shop: no default featured, discounted or automatic offers. */
public final class DepotDefaultsTest {
    private static final List<Integer> WITHHELD = List.of(0, 1, 2, 4, 154, 160, 192, 196, 198);

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var items = content.items();
        var rules = content.town();
        Path root = Files.createTempDirectory("tortodrone-depot-defaults-");
        try {
            var db = new Database(root.resolve("fresh"), false);
            var depot = new DepotStore(db, items, rules);
            var catalog = depot.catalog();
            check(
                    catalog.offers().size() == 328 && catalog.offers().stream().allMatch(o -> o.enabled()),
                    "complete supported official catalogue installed");
            check(catalog.offers().stream().noneMatch(o -> o.featured()), "no default offer is featured");
            check(
                    catalog.offers().stream()
                            .noneMatch(o -> o.sale() || o.originalPrice() != 0 || o.promotionId() != 0),
                    "no default offer is a sale or automatic special");
            check(
                    new DepotStore(new Database(root.resolve("fresh"), false), items, rules)
                            .catalog()
                            .equals(catalog),
                    "restart serves the same plain catalogue");

            // An explicit administrator choice is data, not a seed default: it survives restarts.
            Path edited = root.resolve("edited");
            var admin = new Database(edited, false);
            admin.write(c -> {
                try (var s = c.createStatement()) {
                    s.execute("UPDATE town_depot_offers SET featured=1,energy=1601 WHERE id=0");
                }
                return null;
            });
            var kept = new DepotStore(new Database(edited, false), items, rules).snapshot();
            check(kept.offers().getFirst().featured(), "administrator-edited rows keep their featured flag");

            check(
                    items.require("Gear/Shield/Heater Shield").grantable()
                            && items.require("Gear/Shield/Omega Shell").grantable()
                            && items.require("Weapon/Bomb/Big Angry Bomb").grantable(),
                    "formerly unsupported native equipment is deliverable");

            // Promotions still provide temporary featured/discount offers for administrators who want them.
            var offer = catalog.offers().stream()
                    .filter(o -> o.enabled() && o.good().energy() > 10)
                    .findFirst()
                    .orElseThrow();
            long now = System.currentTimeMillis();
            depot.schedule(
                    catalog.revision(),
                    new DepotStore.Promotion(
                            0,
                            offer.id(),
                            now - 1000,
                            now + 3600000,
                            0,
                            offer.good().energy() - 10,
                            null,
                            true,
                            false));
            var promoted = depot.catalog().offers().stream()
                    .filter(o -> o.id() == offer.id())
                    .findFirst()
                    .orElseThrow();
            check(
                    promoted.featured()
                            && !promoted.sale()
                            && promoted.originalPrice() == 0
                            && promoted.promotionId() > 0,
                    "promotion featured flag and direct price remain available");
            System.out.println(
                    "PASS: plain 328-offer defaults, explicit featured choices preserved, promotions still supported");
        } finally {
            ContentFixture.delete(root);
        }
    }
}
