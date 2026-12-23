package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.AccountStore;
import org.tortodrone.character.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;

/** First-run creation/checkpoints use production storage, without simulating a successful fight. */
public final class OpeningProgressTest {
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-opening-");
        try (var accounts = new AccountStore(home, false, ItemCatalog.starter())) {
            accounts.create("OpeningOwner", "opening-password".toCharArray());
            var db = new Database(home, false);
            var store = new CharacterStore(db, 1, "OpeningOwner");
            var old = store.create(knight("Existing-Knight"));
            var original = store.worldProfile(old.name(), 1);
            store.lastTownScene(old.id(), 1, 2);
            check(
                    original.progress().openingStage() == -1
                            && original.progress().progressFlags() == 20,
                    "unmarked existing/imported knights keep their completed intro");
            refused(() -> store.createForOpening(knight("Bad-Owner"), -1));
            db.write(c -> {
                try (var s = c.createStatement()) {
                    org.tortodrone.support.TestTriggers.create(
                            c,
                            "CREATE TRIGGER reject_opening BEFORE INSERT ON metadata WHEN NEW.key GLOB 'world.*.opening-stage' BEGIN SELECT RAISE(ABORT,'injected checkpoint failure'); END");
                }
                return null;
            });
            refused(() -> store.createForOpening(knight("Fresh-Knight"), 1));
            check(
                    store.roster().size() == 1
                            && store.worldProfile(old.name(), 1).equals(original),
                    "failed checkpoint creation rolls back roster, inventory and ID allocation");
            db.write(c -> {
                try (var s = c.createStatement()) {
                    org.tortodrone.support.TestTriggers.drop(c, "reject_opening");
                }
                return null;
            });
            var fresh = store.createForOpening(knight("Fresh-Knight"), 1);
            var before = store.worldProfile(fresh.name(), 1);
            check(
                    fresh.id() == 2
                            && before.worldId() == original.worldId() + 1
                            && before.items().size() == 5,
                    "atomic fresh creation has exactly five intended starters and no burned IDs");
            check(
                    before.progress().crashSiteIncomplete()
                            && !before.progress().tutorialComplete()
                            && before.progress().progressFlags() == 0,
                    "fresh knight has neither tutorial nor Haven completion");
            var reopened = new CharacterStore(new Database(home, false), 1, "OpeningOwner");
            check(
                    reopened.worldProfile(fresh.name(), 1).equals(before),
                    "interrupted opening survives reconnect without inventory or progress mutation");
            refused(() -> db.completeTutorial(1, fresh.id(), 2, before.worldId(), before.revision()));
            String key = "world." + before.worldId() + ".opening-stage";
            db.write(c -> {
                try (var s = c.createStatement()) {
                    org.tortodrone.support.TestTriggers.create(
                            c,
                            "CREATE TRIGGER reject_checkpoint BEFORE UPDATE ON metadata WHEN NEW.key='" + key
                                    + "' BEGIN SELECT RAISE(ABORT,'injected completion failure'); END");
                }
                return null;
            });
            refused(() -> store.completeTutorial(fresh.id(), 1, before));
            check(
                    store.worldProfile(fresh.name(), 1).equals(before) && store.lastTownScene(fresh.id(), 1) == 0,
                    "failed completion cannot publish Haven, receipt or checkpoint");
            db.write(c -> {
                try (var s = c.createStatement()) {
                    org.tortodrone.support.TestTriggers.drop(c, "reject_checkpoint");
                }
                return null;
            });
            var after = store.completeTutorial(fresh.id(), 1, before);
            check(
                    after.progress().openingStage() == 3
                            && after.progress().tutorialComplete()
                            && after.progress().progressFlags() == 20
                            && store.lastTownScene(fresh.id(), 1) == 1,
                    "tutorial settlement commits direct Haven arrival and town access together");
            check(
                    after.items().equals(before.items())
                            && after.progress().rankPair().equals("2-1")
                            && after.progress().prestige() == 0,
                    "official 2-1 arrival rank without invented prestige or arsenal items");
            check(
                    store.completeTutorial(fresh.id(), 1, before).equals(after),
                    "replayed settlement grants nothing twice");
            check(
                    intro(store.worldProfile(old.name(), 1)).equals(intro(original))
                            && store.lastTownScene(old.id(), 1) == 2,
                    "new onboarding never resets an existing knight or saved location");
            var state = db.rosterState(1);
            refused(() -> db.saveRoster(1, state.knights(), state.next(), 1, state.revision(), old.id()));
            check(
                    intro(store.worldProfile(old.name(), 1)).equals(intro(original)),
                    "existing identity cannot be relabeled as a new opening knight");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
        System.out.println(
                "PASS: authenticated atomic first-run creation, rollback, grandfathering, durable Crash Site/Haven checkpoints, exact starters and duplicate settlement");
    }
    /** Achievements are account-scoped, so a fresh knight's settlement also unlocks account receipts. */
    private static org.tortodrone.core.character.WorldProfile intro(
            org.tortodrone.core.character.WorldProfile profile) {
        return profile.withAchievements(org.tortodrone.core.character.AchievementState.EMPTY);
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

    private interface Operation {
        void run() throws Exception;
    }

    private static void refused(Operation op) throws Exception {
        try {
            op.run();
            throw new AssertionError("Invalid opening operation accepted");
        } catch (IOException expected) {
        }
    }
}
