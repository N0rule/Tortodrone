package org.tortodrone.core.character;

/**
 * The occupant badge the installed client draws in its player list and nameplate, as published in
 * {@code ProjectXOccupantInfo.type}. The stock client derives it in
 * {@code PlayerObject.Qr()}: the game-master flag wins, then an admin token with stealth clear
 * shows the OOO shield, and everything else keeps the normal badge.
 */
public enum OccupantBadge {
    NORMAL(0),
    GAME_MASTER(2),
    OOO(3);

    private final int code;

    OccupantBadge(int code) {
        this.code = code;
    }

    /** The wire value of the client's {@code PlayerObject$Type} ordinal. */
    public int code() {
        return code;
    }

    /** Exactly what {@code PlayerObject.Qr()} publishes for these flags and tokens. */
    public static OccupantBadge of(int flags, int tokens) {
        if ((flags & ClientFlags.GAME_MASTER_BADGE) != 0) return GAME_MASTER;
        if ((tokens & ClientFlags.TOKEN_ADMIN) != 0 && (flags & ClientFlags.STEALTH) == 0) return OOO;
        return NORMAL;
    }
}
