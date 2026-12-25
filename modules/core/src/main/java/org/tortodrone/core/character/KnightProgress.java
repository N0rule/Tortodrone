package org.tortodrone.core.character;

/** Saved mission rank and prestige; these never fabricate mission completions. */
public record KnightProgress(int rank, int subrank, int prestige, int openingStage) {
    /** Missing opening metadata grandfathers an existing/imported knight. */
    public KnightProgress(int rank, int subrank, int prestige) {
        this(rank, subrank, prestige, -1);
    }

    public static final KnightProgress RECRUIT = new KnightProgress(1, 1, 0);

    public KnightProgress {
        if (rank < 1
                || rank > 10
                || subrank < 1
                || subrank > 4
                || prestige < 0
                || openingStage < -1
                || openingStage > 3) throw new IllegalArgumentException("Invalid rank or prestige");
    }

    public int prestigeRank() {
        int result = 0;
        for (int threshold : new int[] {5000, 10000, 15000, 25000, 45000}) if (prestige >= threshold) result++;
        return result;
    }

    public String rankPair() {
        return rank + "-" + subrank;
    }

    public int equipmentFlags() {
        return (rank >= 3 ? 64 : 0) | (rank >= 5 ? 128 : 0) | (rank >= 6 ? 256 : 0) | (rank >= 8 ? 512 : 0);
    }

    public boolean crashSiteIncomplete() {
        return openingStage == 0;
    }

    public boolean tutorialComplete() {
        return openingStage != 0;
    }
    /** Haven access; new Crash Site completions arrive there directly (stage 3). */
    private static final int HAVEN_ACCESS = 4;

    /** The stock client's own {@code progressFlags & 4} latch: a knight who left the Crash Site. */
    public boolean havenAccess() {
        return (progressFlags() & HAVEN_ACCESS) != 0;
    }
    /**
     * "Already past the intro" latch. The stock client's mission panel gates the Activities
     * Missions entry on this bit or on a {@code securing_camp} completion; it also uses the bit to
     * drop the first-clear Proto Bomb from that mission's settlement dialog, which is safe here
     * because a knight carrying it has already left the Crash Site.
     */
    private static final int MISSIONS_ENABLED = 16;

    public int progressFlags() {
        boolean pastIntro = openingStage < 0 || openingStage == 3;
        return equipmentFlags() | (pastIntro ? HAVEN_ACCESS | MISSIONS_ENABLED : 0);
    }
}
