package org.tortodrone.core.character;

/**
 * The installed client's {@code PlayerObject.flags} bits that stock chat and the F3 dashboard
 * expose through {@code /toggle}. Names and values match the installed
 * {@code ProjectXChatDirector} command map; nothing here grants server authority.
 */
public final class ClientFlags {
    public static final int INVINCIBLE = 1;
    public static final int INVISIBLE = 2;
    public static final int STEALTH = 4;
    public static final int UNCOLLIDABLE = 8;
    public static final int FAST = 16;
    public static final int UNLIMITED = 64;
    public static final int DEBUG = 128;
    public static final int GAME_MASTER_BADGE = 256;
    public static final int MONSTER_NUMBER = 512;
    public static final int MISSION_TEST = 2048;
    public static final int BYPASS_RESTRICTIONS = 8192;

    /** {@code ProjectXTokenRing} bits; staff accounts publish {@code ADMIN | SUPPORT}. */
    public static final int TOKEN_ADMIN = 1;

    public static final int TOKEN_SUPPORT = 8;

    /** Set by the server when the opening mission is complete; never a stored toggle. */
    public static final int TUTORIAL_COMPLETE = 32;

    /** Set by the server for the inspection-hidden state; never a stored toggle. */
    public static final int INSPECTION_HIDDEN = 1024;

    /** Every bit {@code /toggle} can change, and the only bits persisted per knight. */
    public static final int TOGGLEABLE = INVINCIBLE
            | INVISIBLE
            | STEALTH
            | UNCOLLIDABLE
            | FAST
            | UNLIMITED
            | DEBUG
            | GAME_MASTER_BADGE
            | MONSTER_NUMBER
            | MISSION_TEST
            | BYPASS_RESTRICTIONS;

    /** Bits a Game Master may hide or show; the caller is already role-checked. */
    public static final int STAFF_ONLY = GAME_MASTER_BADGE | MISSION_TEST | BYPASS_RESTRICTIONS;

    private ClientFlags() {}

    /** True for exactly one known bit; combined or unknown values are refused. */
    public static boolean toggleable(int flag) {
        return flag != 0 && (flag & (flag - 1)) == 0 && (flag & TOGGLEABLE) == flag;
    }

    /** True when every stored bit is one {@code /toggle} may persist. */
    public static boolean storable(int flags) {
        return flags >= 0 && (flags & ~TOGGLEABLE) == 0;
    }

    /** The stock command name for one bit, or a hexadecimal description. */
    public static String name(int flag) {
        return switch (flag) {
            case INVINCIBLE -> "invincible";
            case INVISIBLE -> "invisible";
            case STEALTH -> "stealth";
            case UNCOLLIDABLE -> "uncollidable";
            case FAST -> "fast";
            case UNLIMITED -> "unlimited";
            case DEBUG -> "debug";
            case GAME_MASTER_BADGE -> "game_master";
            case MONSTER_NUMBER -> "monster_number";
            case MISSION_TEST -> "mission_test";
            case BYPASS_RESTRICTIONS -> "bypass_restrictions";
            default -> "0x" + Integer.toHexString(flag);
        };
    }
}
