package org.tortodrone.core.character;

import java.util.*;

/** Modern opening cards only: installed mission/spawn-table configs and live 2026-09-10 route.
 * Definitions are not proof of floor gameplay support. Concrete item rewards live once in
 * {@code content/missions/<id>/grants.yml} and are paid through the mission catalogue. */
public enum OpeningMission {
    SECURING_CAMP("securing_camp", "Rank/01/1.1/Rhendon Mission Intro", 1, 1, 10, 1, 1),
    ANCIENT_GENERATOR("ancient_generator", "Rank/01/1.2/The Ancient Generator", 1, 2, 10, 1, 2),
    FIRST_CONTACT("first_contact_b", "Rank/01/1.3/First Contact B", 1, 3, 5, 2, 2),
    CROSSING_CHASM("crossing_chasm_b", "Rank/01/1.4/Crossing the Chasm B", 1, 4, 10, 2, 3),
    WELCOME_HAVEN("welcome_to_haven", "Rank/02/2.1/Welcome to Haven!", 2, 1, 10, 3, 3);
    private final String id, config;
    private final int rank, subrank, prestige, stage, nextStage;

    OpeningMission(String id, String config, int rank, int subrank, int prestige, int stage, int nextStage) {
        this.id = id;
        this.config = config;
        this.rank = rank;
        this.subrank = subrank;
        this.prestige = prestige;
        this.stage = stage;
        this.nextStage = nextStage;
    }

    public String id() {
        return id;
    }

    public String config() {
        return config;
    }

    public int rank() {
        return rank;
    }

    public int subrank() {
        return subrank;
    }

    public int prestige() {
        return prestige;
    }

    public int stage() {
        return stage;
    }

    public int nextStage() {
        return nextStage;
    }

    public boolean gate() {
        return this == ANCIENT_GENERATOR || this == CROSSING_CHASM;
    }
    /** Since the 2026-11-05 new-player route, knights reach Haven at 2-1 straight from Crash Site,
     * so Welcome to Haven needs only its rank and Haven stage, not a Crossing the Chasm receipt. */
    public OpeningMission prerequisite() {
        return ordinal() == 0 || this == WELCOME_HAVEN ? null : values()[ordinal() - 1];
    }

    public int nextRank() {
        return this == CROSSING_CHASM ? 2 : rank;
    }

    public int nextSubrank() {
        return this == WELCOME_HAVEN || this == CROSSING_CHASM ? 1 : subrank + 1;
    }

    public static OpeningMission byId(String id) {
        return Arrays.stream(values()).filter(m -> m.id.equals(id)).findFirst().orElse(null);
    }

    public boolean eligible(KnightProgress progress, Set<OpeningMission> completed) {
        if (completed.contains(this)) return false;
        if (comparison(rank, subrank, progress.rank(), progress.subrank()) > 0) return false;
        if (progress.openingStage() >= 0 && progress.openingStage() < stage) return false;
        return prerequisite() == null || completed.contains(prerequisite());
    }

    private static int comparison(int rank, int subrank, int otherRank, int otherSubrank) {
        return rank != otherRank ? Integer.compare(rank, otherRank) : Integer.compare(subrank, otherSubrank);
    }
}
