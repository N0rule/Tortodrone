package org.tortodrone.core.world;

/** Wire bit layout of the stock DungeonInputFrame._flags, as built by the native
 * client controller (com.threerings.projectx.dungeon.client.n, extending
 * projectx.client.dB and tudey.a.a; verified against the installed 20261218170451 jars —
 * see local/client-decompile/DECOMPILE.md §4 "input frames" — and against 753,446 captured
 * retail input frames).
 *
 * The 2026-12-18 client added two base bits below the dungeon bindings (auto-walk run and a
 * transient interaction latch), so the weapon slot moved from bits 3-5 to bits 5-7 and every
 * dungeon binding moved up two bits. Movement direction is NOT in these bits: the frame
 * carries rotation/direction as floats. */
public final class InputBits {
    /** Movement magnitude present (analogstick/keys above threshold). */
    public static final int MOVING = 1;
    /** A UI window (inventory, dialogs, modal) currently owns the input focus. */
    public static final int UI_WINDOW = 2;
    /** Attack / use weapon; the client latches its transitions into actionChanged. */
    public static final int ACTION = 4;
    /** Auto-walk "run in" bit the town controller authors; input this server never acts on. */
    public static final int AUTO_WALK = 8;
    /** Transient client interaction latch, cleared right after the frame is published. */
    public static final int INTERACTION = 16;
    /** Selected weapon slot 0..3 (5 = driving, 6 = the equipment slot 13 mask item):
     * (flags & WEAPON_SLOT_MASK) >>> WEAPON_SLOT_SHIFT. */
    public static final int WEAPON_SLOT_MASK = 224, WEAPON_SLOT_SHIFT = 5;
    /** Weapon-slot indices the native loadout exposes as WEAPON_1..WEAPON_4. */
    public static final int WEAPON_SLOTS = 4;
    /** Selector bits for slot 0..7, including the client's non-weapon selectors (5 drive,
     *  6 equipment slot 13): (flags & WEAPON_SLOT_MASK) >>> WEAPON_SLOT_SHIFT. */
    public static int weaponSlot(int slot) {
        if (slot < 0 || slot > 7) throw new IllegalArgumentException("Invalid weapon slot selector");
        return slot << WEAPON_SLOT_SHIFT;
    }
    /** Decode the selected weapon slot from frame flags; -1 for the non-weapon selectors
     *  4..7 (including drive and the equipment slot 13 mask item) and undefined values. */
    public static int weaponIndex(int flags) {
        int index = (flags & WEAPON_SLOT_MASK) >>> WEAPON_SLOT_SHIFT;
        return index < WEAPON_SLOTS ? index : -1;
    }
    /** Shield held up (defend). */
    public static final int DEFEND = 256;
    /** Battle-sprite skill: 0 = none, 1..3 = SPRITE_ACTION_1..3. */
    public static final int SPRITE_SKILL_MASK = 1536, SPRITE_SKILL_SHIFT = 9;
    /** Sprite skill selector 1..3, already shifted into {@link #SPRITE_SKILL_MASK}. */
    public static final int SPRITE_SKILL_1 = 1 << SPRITE_SKILL_SHIFT,
            SPRITE_SKILL_2 = 2 << SPRITE_SKILL_SHIFT,
            SPRITE_SKILL_3 = 3 << SPRITE_SKILL_SHIFT;
    /** Decode the battle-sprite skill index from frame flags (0 = no skill press). */
    public static int spriteSkill(int flags) {
        return (flags & SPRITE_SKILL_MASK) >>> SPRITE_SKILL_SHIFT;
    }
    /** Auto-targeting toggle (client preference; also forced on by a pref). */
    public static final int AUTO_TARGET = 2048;

    public static final int DODGE = 4096;
    public static final int SHIELD_BASH = 8192;
    /** Bits 0-13: the complete defined input layout. */
    public static final int DEFINED_MASK = 16383;

    private InputBits() {}
}
