package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.tortodrone.core.character.KnightProgress;
import org.tortodrone.core.mission.MissionCatalog;
import org.tortodrone.core.mission.MissionSchedule;

/** Pins the native choose-exchange pools and availability clock against the installed client. */
public final class MissionExchangeCatalogTest {
    private static final ZoneId ZONE = ZoneId.of("PST8PDT");

    private MissionExchangeCatalogTest() {}

    public static void main(String[] args) throws Exception {
        var catalog = ContentManager.load(Path.of(".")).missions();
        var exchanges = catalog.missions().stream()
                .filter(mission -> mission.requirement().type().equals("choose_exchange"))
                .toList();
        check(exchanges.size() == 32, "all 32 imported choose-exchange missions have native pools");
        for (var mission : exchanges) {
            check(
                    !catalog.exchangeItems(mission.id()).isEmpty(),
                    mission.id() + " resolves at least one candidate item");
            check(
                    catalog.dailyIngredients(mission.id(), 12345, noon(2026, 12, 25)) != null,
                    mission.id() + " builds a daily row");
        }
        check(
                catalog.dailyIngredients("time_to_crafty", 12345, noon(2026, 12, 25)) == null,
                "a plain exchange has no choose-exchange pool");

        // Values below come from the installed client's RandomChooseExchange for the same seed
        // inputs: knight 12345 (or 777) and local noon.
        same(catalog.dailyIngredients("p_r3_mat_0", 12345, noon(2026, 12, 25)), "Material/Green Shard:1");
        same(
                catalog.dailyIngredients("p_r3_mat_01", 12345, noon(2026, 12, 25)),
                "Material/Blue Shard:2,Material/Gel Drop:1");
        same(
                catalog.dailyIngredients("p_r3_min", 12345, noon(2026, 12, 25)),
                "Mineral/Inventory/Crimsonite:10,Mineral/Inventory/Valestone:10");
        same(catalog.dailyIngredients("p_r9_weap_5", 12345, noon(2026, 12, 25)), "Weapon/Sword/Furious Flamberge:1");
        same(catalog.dailyIngredients("p_r4_mat_2", 12345, noon(2026, 12, 25)), "Material/Power Cell:1");
        same(catalog.dailyIngredients("p_r3_mat_0", 777, noon(2026, 12, 25)), "Material/Dark Shard:1");
        same(
                catalog.dailyIngredients("p_r3_mat_01", 777, noon(2026, 12, 25)),
                "Material/Dark Shard:2,Material/Gel Drop:1");
        same(
                catalog.dailyIngredients("p_r3_min", 777, noon(2026, 12, 25)),
                "Mineral/Inventory/Luminite:10,Mineral/Inventory/Dark Matter:10");
        same(catalog.dailyIngredients("p_r9_weap_5", 777, noon(2026, 12, 25)), "Weapon/Sword/Cold Iron Vanquisher:1");
        same(catalog.dailyIngredients("p_r3_mat_0", 12345, noon(2027, 1, 15)), "Material/Red Shard:1");
        same(
                catalog.dailyIngredients("p_r3_mat_01", 12345, noon(2027, 1, 15)),
                "Material/Blue Shard:2,Material/Scrap Metal:1");
        same(catalog.dailyIngredients("p_r9_weap_5", 12345, noon(2027, 1, 15)), "Weapon/Sword/Glacius:1");
        same(catalog.dailyIngredients("p_r4_mat_2", 12345, noon(2027, 1, 15)), "Material/Cooling Cell:1");
        same(catalog.dailyIngredients("p_r3_mat_0", 777, noon(2027, 1, 15)), "Material/Green Shard:1");
        same(
                catalog.dailyIngredients("p_r3_mat_01", 777, noon(2027, 1, 15)),
                "Material/Red Shard:2,Material/Bronze Bolt:1");
        same(catalog.dailyIngredients("p_r9_weap_5", 777, noon(2027, 1, 15)), "Weapon/Handgun/Callahan:1");
        same(catalog.dailyIngredients("p_r4_mat_2", 777, noon(2027, 1, 15)), "Material/Owlite Feather:1");

        long noon = noon(2026, 12, 25);
        same(catalog.dailyIngredients("p_r3_mat_0", 12345, dayMinute(2026, 12, 25, 0, 1)), "Material/Green Shard:1");
        same(catalog.dailyIngredients("p_r3_mat_0", 12345, dayMinute(2026, 12, 25, 23, 59)), "Material/Green Shard:1");

        var schedule = catalog.mission("p_r3_mat_0").restrictions().stream()
                .filter(restriction -> restriction.type().equals("schedule"))
                .findFirst()
                .orElseThrow();
        check(
                MissionSchedule.scheduledToday(schedule.refTime(), schedule.interval(), noon)
                        && MissionSchedule.scheduledToday(schedule.refTime(), schedule.interval(), noon(2026, 12, 31))
                        && MissionSchedule.scheduledToday(schedule.refTime(), schedule.interval(), noon(2026, 12, 19)),
                "the 6-day schedule matches the client's own true days");
        check(
                !MissionSchedule.scheduledToday(schedule.refTime(), schedule.interval(), noon(2026, 12, 24))
                        && !MissionSchedule.scheduledToday(schedule.refTime(), schedule.interval(), noon(2026, 12, 20)),
                "the 6-day schedule matches the client's own false days");
        check(
                MissionSchedule.parseInterval("6d") == 6L * 86_400_000L
                        && MissionSchedule.parseInterval("1d 2h") == 26L * 3_600_000L,
                "duration tokens parse like the client's Duration.parse");

        check(
                catalog.dailyAvailable("p_r3_mat_0", progress(3, 1), Set.of(), noon)
                        && catalog.dailyAvailable("p_r3_mat_0", progress(3, 4), Set.of(), noon),
                "rank range 3-1 and 3-4 are allowed on a scheduled day");
        check(
                !catalog.dailyAvailable("p_r3_mat_0", progress(2, 4), Set.of(), noon)
                        && !catalog.dailyAvailable("p_r3_mat_0", progress(4, 1), Set.of(), noon),
                "ranks outside the stock 3..4.0 range are refused, matching the client's own maxSubrank=0");
        check(
                !catalog.dailyAvailable("p_r3_mat_0", progress(3, 1), Set.of(), noon(2026, 12, 24)),
                "an off-cycle day is refused");
        check(
                !catalog.dailyAvailable("time_to_crafty", progress(10, 4), Set.of(), noon),
                "only prestige missions are checked as daily prestige rows");

        check(catalog.prestige("p_r3_mat_0") == 20, "LOW prestige exchange pays the 20-point band");
        check(catalog.prestige("p_r3_mat_01") == 60, "HIGH prestige exchange pays the 60-point band");
        check(
                catalog.prestige("shadow_beast")
                        == catalog.property("Rank/Rank 3").prestigeMax(),
                "rank mission prestige still comes from its own property band");

        System.out.println(
                "PASS: 32 native choose-exchange pools reproduce the client's daily rows, schedule and rank gating, and prestige bands");
    }

    private static void same(List<MissionCatalog.Ingredient> actual, String expected) {
        var want = new ArrayList<MissionCatalog.Ingredient>();
        for (String part : expected.split(",")) {
            String[] fields = part.split(":");
            want.add(new MissionCatalog.Ingredient(fields[0], Integer.parseInt(fields[1])));
        }
        check(actual != null && actual.equals(want), "daily row " + actual + " matches " + want);
    }

    private static KnightProgress progress(int rank, int subrank) {
        return new KnightProgress(rank, subrank, 0);
    }

    private static long noon(int year, int month, int day) {
        return dayMinute(year, month, day, 12, 0);
    }

    private static long dayMinute(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZONE)
                .toInstant()
                .toEpochMilli();
    }
}
