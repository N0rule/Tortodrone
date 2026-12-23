package org.tortodrone.core.config;

/**
 * Operational scene and party limits. Defaults preserve the stock tuning; an operator tunes them
 * in {@code config/server.yml} without touching simulation code.
 *
 * <p>{@code tickMillis} is the publication cadence of one scene lane, {@code maxActiveScenes} caps
 * concurrent scene lanes, and the actor/monster bounds keep one busy floor from growing without
 * limit. {@code reconnectGraceMillis} is how long a disconnected knight keeps a party rejoin claim.
 */
public record SimulationSettings(
        long tickMillis,
        int maxActiveScenes,
        int maxShotActors,
        int maxAliveMonsters,
        int maxEngagedMonsters,
        long reconnectGraceMillis) {
    public static final long DEFAULT_TICK_MILLIS = 50;
    public static final int DEFAULT_MAX_ACTIVE_SCENES = 256;
    public static final int DEFAULT_MAX_SHOT_ACTORS = 512;
    public static final int DEFAULT_MAX_ALIVE_MONSTERS = 64;
    public static final int DEFAULT_MAX_ENGAGED_MONSTERS = 32;
    public static final long DEFAULT_RECONNECT_GRACE_MILLIS = 120_000;

    public static final SimulationSettings DEFAULTS = new SimulationSettings(
            DEFAULT_TICK_MILLIS,
            DEFAULT_MAX_ACTIVE_SCENES,
            DEFAULT_MAX_SHOT_ACTORS,
            DEFAULT_MAX_ALIVE_MONSTERS,
            DEFAULT_MAX_ENGAGED_MONSTERS,
            DEFAULT_RECONNECT_GRACE_MILLIS);

    public SimulationSettings {
        if (tickMillis < 1 || tickMillis > 1000) throw new IllegalArgumentException("tickMillis");
        if (maxActiveScenes < 1 || maxShotActors < 1) throw new IllegalArgumentException("scene caps");
        if (maxAliveMonsters < 1 || maxEngagedMonsters < 1 || maxEngagedMonsters > maxAliveMonsters)
            throw new IllegalArgumentException("monster caps");
        if (reconnectGraceMillis < 0 || reconnectGraceMillis > 86_400_000L)
            throw new IllegalArgumentException("reconnectGraceMillis");
    }
}
