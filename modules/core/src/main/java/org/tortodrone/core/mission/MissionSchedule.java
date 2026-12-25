package org.tortodrone.core.mission;

import java.time.*;

/** The stock client's mission clock: local midnights in {@code PST8PDT} (its default
 *  {@code time_zone}) and the prestige {@code FixedDayInterval} schedule rule. */
public final class MissionSchedule {
    private MissionSchedule() {}

    public static final ZoneId ZONE = ZoneId.of("PST8PDT");
    private static final long DAY = 86_400_000L;
    private static final String[] CODES = {"ms", "s", "m", "h", "d", "w"};
    private static final long[] MILLIS = {1L, 1_000L, 60_000L, 3_600_000L, DAY, 7 * DAY};

    /** {@code z.aC}: the instant at local midnight for the day containing {@code millis}. */
    public static long dayStart(long millis) {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), ZONE)
                .toLocalDate()
                .atStartOfDay(ZONE)
                .toInstant()
                .toEpochMilli();
    }

    /** {@code MissionConfig.Schedule}: the current fixed-day period started today. */
    public static boolean scheduledToday(long refTime, String interval, long now) {
        long today = dayStart(now);
        long start = dayStart(refTime);
        // z.d compares Calendar.ZONE_OFFSET, the raw offset, so a DST change between the two
        // instants does not shift the reference; PST8PDT keeps a constant raw offset.
        start += rawOffset(start) - rawOffset(today);
        long period = Math.max(DAY, parseInterval(interval));
        if (now < start) return false;
        long boundary = now - (now - start) % period;
        return dayStart(boundary) == today;
    }

    /** {@code com.threerings.projectx.util.Duration.parse}: whitespace-separated unit tokens. */
    public static long parseInterval(String text) {
        if (text == null) throw new IllegalArgumentException("Missing schedule interval");
        long total = 0;
        for (String token : text.trim().split("\\s+")) {
            if (token.isEmpty()) continue;
            boolean matched = false;
            for (int i = 0; i < CODES.length; i++) {
                if (!token.endsWith(CODES[i])) continue;
                long count;
                try {
                    count = Long.parseLong(token.substring(0, token.length() - CODES[i].length()));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid schedule interval: " + text, invalid);
                }
                if (count < 0 || count > Long.MAX_VALUE / MILLIS[i])
                    throw new IllegalArgumentException("Invalid schedule interval: " + text);
                total += count * MILLIS[i];
                matched = true;
                break;
            }
            if (!matched) throw new IllegalArgumentException("Invalid schedule interval: " + text);
        }
        return total;
    }

    private static long rawOffset(long millis) {
        return ZONE.getRules().getStandardOffset(Instant.ofEpochMilli(millis)).getTotalSeconds() * 1_000L;
    }
}
