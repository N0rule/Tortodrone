package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.KnightProgress;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.resources.ContentManager;

/** Daily prestige choose-exchange settlement: native list, split stacks, daily reset and gates. */
public final class PrestigeExchangeStoreTest {
    private static final ZoneId ZONE = ZoneId.of("PST8PDT");
    private static final long NOW =
            ZonedDateTime.of(2026, 12, 25, 12, 0, 0, 0, ZONE).toInstant().toEpochMilli();
    private static final long DAY = 86_400_000L;

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        String mission = "p_r3_mat_0";
        check(
                content.missions().dailyAvailable(mission, new KnightProgress(3, 1, 0), Set.of(), NOW),
                "fixture day schedules the chosen prestige exchange");
        check(content.missions().prestige(mission) == 20, "fixture mission pays the LOW prestige band");
        Path home = Files.createTempDirectory("tortodrone-prestige-exchange-");
        try {
            var db = new Database(home, true);
            var protection = new Passwords.Protection(new byte[16], new byte[32]);
            int account = db.create("PrestigeOwner", protection, false);
            var owner = new CharacterStore(db, account, "PrestigeOwner", content.items());
            // Move the global world counter so the wire knight id (world id) cannot coincide
            // with the per-account roster id by accident.
            setNextWorldId(db, 2);
            var knight = owner.createForOpening(knight("Prestige-Knight"), 1);
            int world = owner.worldProfile(knight.name(), 1).worldId();
            check(world != knight.id(), "the stock client's knight id is the global world id, not the roster id");
            setRank(db, world, 31);
            var inventory = new TownStore(db, content.items(), content.town());
            var store = new OpeningMissionStore(db, content.items(), content.town(), content.missions(), () -> NOW);
            var wanted = content.missions().dailyIngredients(mission, world, NOW);
            check(
                    !content.missions()
                            .dailyIngredients(mission, knight.id(), NOW)
                            .equals(wanted),
                    "the roster id would seed a different daily pool than the client's wire id");
            check(wanted != null && wanted.size() == 1, "the fixture day demands one material");

            var first = wanted.getFirst();
            var seeded = owner.worldProfile(knight.name(), 1);
            long stack =
                    db.write(c -> inventory.create(c, seeded, first.item(), first.count() + 3, false, 0, 0, List.of()));
            var before = owner.worldProfile(knight.name(), 1);
            var settled = store.exchange(account, knight.id(), 1, before, mission, new long[] {stack});
            check(
                    settled.first()
                            && settled.completion().missionId().equals(mission)
                            && settled.completion().completed() == NOW
                            && settled.completion().difficulty().equals("MEDIUM"),
                    "a scheduled prestige exchange completes with a fixed MEDIUM receipt");
            check(!settled.replaced(), "the first turn-in adds a new completion entry");
            check(
                    settled.profile().progress().prestige() == before.progress().prestige() + 20,
                    "the mission's own LOW band is credited");
            check(
                    settled.profile().items().stream()
                                    .filter(item -> item.id() == stack)
                                    .mapToInt(WorldProfile.Item::count)
                                    .sum()
                            == 3,
                    "a split stack is consumed only up to the demanded count");
            check(store.load(account, knight.id(), 1).get(mission).completed() == NOW, "the daily receipt is durable");

            var seededAgain = owner.worldProfile(knight.name(), 1);
            long again = db.write(
                    c -> inventory.create(c, seededAgain, first.item(), first.count(), false, 0, 0, List.of()));
            var sameDay = owner.worldProfile(knight.name(), 1);
            refused(() -> store.exchange(account, knight.id(), 1, sameDay, mission, new long[] {again}));
            check(
                    owner.worldProfile(knight.name(), 1).equals(sameDay),
                    "a second same-day turn-in consumes nothing and pays nothing");

            setReceipt(db, world, mission, NOW - DAY);
            var yesterday = owner.worldProfile(knight.name(), 1);
            var repeated = store.exchange(account, knight.id(), 1, yesterday, mission, new long[] {again});
            check(
                    repeated.first()
                            && repeated.completion().completed() == NOW
                            && repeated.profile().progress().prestige()
                                    == yesterday.progress().prestige() + 20,
                    "a receipt before today's PST midnight allows the next daily turn-in");
            check(repeated.replaced(), "the next day's turn-in replaces the entry the knight already holds");

            int lowAccount = db.create("PrestigeLow", protection, false);
            var low = new CharacterStore(db, lowAccount, "PrestigeLow", content.items());
            var lowKnight = low.createForOpening(knight("Prestige-Low"), 1);
            int lowWorld = low.worldProfile(lowKnight.name(), 1).worldId();
            setRank(db, lowWorld, 24);
            var lowStore = new OpeningMissionStore(db, content.items(), content.town(), content.missions(), () -> NOW);
            var lowBefore = low.worldProfile(lowKnight.name(), 1);
            refused(() -> lowStore.exchange(lowAccount, lowKnight.id(), 1, lowBefore, mission, new long[] {}));
            check(
                    low.worldProfile(lowKnight.name(), 1).equals(lowBefore),
                    "a rank below the range is refused before anything is consumed");

            setRank(db, lowWorld, 31);
            var offDay =
                    new OpeningMissionStore(db, content.items(), content.town(), content.missions(), () -> NOW - DAY);
            var lowReady = low.worldProfile(lowKnight.name(), 1);
            refused(() -> offDay.exchange(lowAccount, lowKnight.id(), 1, lowReady, mission, new long[] {}));
            check(
                    low.worldProfile(lowKnight.name(), 1).equals(lowReady),
                    "an off-cycle day is refused before anything is consumed");

            setReceipt(db, world, mission, NOW - DAY);
            var seededWrong = owner.worldProfile(knight.name(), 1);
            long wrong =
                    db.write(c -> inventory.create(c, seededWrong, "Material/Sharp Fang", 1, false, 0, 0, List.of()));
            var wrongBefore = owner.worldProfile(knight.name(), 1);
            refused(() -> store.exchange(account, knight.id(), 1, wrongBefore, mission, new long[] {wrong}));
            check(
                    owner.worldProfile(knight.name(), 1).equals(wrongBefore),
                    "an item outside today's demand is refused");

            setReceipt(db, world, mission, NOW - DAY);
            var seededLeft = owner.worldProfile(knight.name(), 1);
            long left =
                    db.write(c -> inventory.create(c, seededLeft, first.item(), first.count(), false, 0, 0, List.of()));
            var seededRight = owner.worldProfile(knight.name(), 1);
            long right = db.write(
                    c -> inventory.create(c, seededRight, first.item(), first.count(), false, 0, 0, List.of()));
            var extraBefore = owner.worldProfile(knight.name(), 1);
            refused(() -> store.exchange(account, knight.id(), 1, extraBefore, mission, new long[] {left, right}));
            check(
                    owner.worldProfile(knight.name(), 1).equals(extraBefore),
                    "a second stack beyond the demand is refused");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println(
                "PASS: daily prestige exchanges use the native list, keep split-stack remainders, reset at PST midnight and honor rank/schedule gates");
    }

    private static void setRank(Database db, int world, int rankPair) throws Exception {
        db.write(c -> {
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                s.setString(1, "knight.progress." + world + ".rank");
                s.setString(2, Integer.toString(rankPair));
                s.executeUpdate();
            }
            return null;
        });
    }

    private static void setNextWorldId(Database db, int next) throws Exception {
        db.write(c -> {
            try (var s = c.prepareStatement("UPDATE metadata SET value=? WHERE key='next-world-id'")) {
                s.setString(1, Integer.toString(next));
                if (s.executeUpdate() != 1) throw new IllegalStateException("missing world counter");
            }
            return null;
        });
    }

    private static void setReceipt(Database db, int world, String mission, long completed) throws Exception {
        db.write(c -> {
            try (var s = c.prepareStatement("UPDATE metadata SET value=? WHERE key=?")) {
                s.setString(1, completed + ":MEDIUM");
                s.setString(2, "world." + world + ".mission." + mission);
                if (s.executeUpdate() != 1) throw new IllegalStateException("missing daily receipt");
            }
            return null;
        });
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

    private interface Action {
        void run() throws Exception;
    }

    private static void refused(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Invalid prestige exchange accepted");
        } catch (IOException expected) {
        }
    }
}
