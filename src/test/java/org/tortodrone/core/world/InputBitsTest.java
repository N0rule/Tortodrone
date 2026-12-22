package org.tortodrone.core.world;

import static org.tortodrone.support.TestWire.check;

/** Golden values for the retail {@code DungeonInputFrame._flags} layout (build 20261218170451).
 *  The compat probe checks the same table against the client's own encoders and bindings; this
 *  program keeps the server's copy honest when the client is not available. */
public final class InputBitsTest {
    public static void main(String[] args) {
        check(InputBits.MOVING == 1, "bit 0 is movement magnitude");
        check(InputBits.UI_WINDOW == 2, "bit 1 is the UI window/input suppression bit");
        check(InputBits.ACTION == 4, "bit 2 is attack/use");
        check(InputBits.AUTO_WALK == 8, "bit 3 is the town controller's auto-walk run");
        check(InputBits.INTERACTION == 16, "bit 4 is the transient interaction latch");

        check(
                InputBits.WEAPON_SLOT_MASK == 224 && InputBits.WEAPON_SLOT_SHIFT == 5,
                "bits 5-7 (0xE0) carry the selected slot");
        check(InputBits.WEAPON_SLOTS == 4, "the native loadout exposes four weapon slots");
        check(InputBits.DEFEND == 256, "bit 8 is DEFEND");
        check(
                InputBits.SPRITE_SKILL_MASK == 1536 && InputBits.SPRITE_SKILL_SHIFT == 9,
                "bits 9-10 (0x600) carry the battle-sprite skill");
        check(InputBits.AUTO_TARGET == 2048, "bit 11 is AUTO_TARGET");
        check(InputBits.DODGE == 4096, "bit 12 is DODGE");
        check(InputBits.SHIELD_BASH == 8192, "bit 13 is SHIELD_BASH");
        check(InputBits.DEFINED_MASK == 16383, "bits 0-13 are the complete defined layout");

        int[] bits = {
            InputBits.MOVING,
            InputBits.UI_WINDOW,
            InputBits.ACTION,
            InputBits.AUTO_WALK,
            InputBits.INTERACTION,
            InputBits.DEFEND,
            InputBits.AUTO_TARGET,
            InputBits.DODGE,
            InputBits.SHIELD_BASH
        };
        check(InputBits.DEFINED_MASK == (1 << 14) - 1, "the defined mask has no gaps above the top binding");
        for (int bit : bits) {
            check(Integer.bitCount(bit) == 1, "single-bit binding " + bit);
            check((InputBits.DEFINED_MASK & bit) == bit, "defined mask covers " + bit);
        }
        check(
                (InputBits.DEFEND & InputBits.WEAPON_SLOT_MASK) == 0
                        && (InputBits.SPRITE_SKILL_MASK & InputBits.WEAPON_SLOT_MASK) == 0
                        && (InputBits.SPRITE_SKILL_MASK & InputBits.DEFEND) == 0
                        && (InputBits.AUTO_TARGET & (InputBits.SPRITE_SKILL_MASK | InputBits.DEFEND)) == 0
                        && (InputBits.DODGE & InputBits.AUTO_TARGET) == 0
                        && (InputBits.SHIELD_BASH & InputBits.DODGE) == 0,
                "slot, defend, sprite, auto-target, dodge and bash occupy disjoint bits");

        // Slot 0..7 encode as n << 5, exactly like DungeonInputFrame.aJ (clear 0xE0, then set).
        for (int slot = 0; slot <= 7; slot++) {
            int flags = InputBits.weaponSlot(slot);
            check(flags == slot * 32, "slot " + slot + " encodes to " + slot * 32 + " like DungeonInputFrame.aJ");
            check(
                    InputBits.weaponIndex(flags) == (slot < InputBits.WEAPON_SLOTS ? slot : -1),
                    "slot " + slot + " decodes to a weapon index only for 0-3");
        }
        check(InputBits.spriteSkill(0) == 0, "no sprite bits means no skill press");
        check(InputBits.SPRITE_SKILL_1 == 1 << InputBits.SPRITE_SKILL_SHIFT, "skill 1 is the first selector bit");
        check(InputBits.SPRITE_SKILL_2 == 2 << InputBits.SPRITE_SKILL_SHIFT, "skill 2 is the second selector bit");
        check(InputBits.SPRITE_SKILL_3 == 3 << InputBits.SPRITE_SKILL_SHIFT, "skill 3 is both selector bits");
        // 5 is the town drive and 6 is equipment slot 13: legal on the wire, never a weapon.
        check(InputBits.weaponIndex(InputBits.weaponSlot(5)) == -1, "drive (5) is not a weapon slot");
        check(InputBits.weaponIndex(InputBits.weaponSlot(6)) == -1, "equipment slot 13 (6) is not a weapon slot");
        check(InputBits.weaponIndex(InputBits.MOVING | InputBits.ACTION) == 0, "no slot bits means slot zero");
        check(InputBits.weaponIndex(InputBits.weaponSlot(4)) == -1, "selector 4 is not a weapon slot");
        boolean rejected = false;
        try {
            InputBits.weaponSlot(8);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "the encoder rejects selectors the wire cannot carry");

        // Skill 0..3 encode as n << 9, exactly like DungeonInputFrame.aK (clear 0x600, then set).
        for (int skill = 0; skill <= 3; skill++) {
            int flags = skill << InputBits.SPRITE_SKILL_SHIFT;
            check(flags == skill * 512, "skill " + skill + " encodes to " + skill * 512);
            check(InputBits.spriteSkill(flags) == skill, "skill " + skill + " round-trips");
        }

        // A realistic frame: slot 1 + held defend + skill 2 + dodge, while walking.
        int frame = InputBits.weaponSlot(1)
                | InputBits.DEFEND
                | InputBits.SPRITE_SKILL_2
                | InputBits.DODGE
                | InputBits.MOVING;
        check(frame == 32 + 256 + 1024 + 4096 + 1, "the composite frame is 5409");
        check((frame & InputBits.DEFEND) != 0, "composite keeps DEFEND");
        check(InputBits.spriteSkill(frame) == 2, "composite keeps sprite skill 2");
        check(InputBits.weaponIndex(frame) == 1, "composite keeps weapon slot 1");
        check((frame & InputBits.DODGE) != 0, "composite keeps DODGE");

        // The pre-2026 build had these two bits lower; a frame from that layout must not be
        // mistaken for the current one, or every dungeon binding silently shifts by two.
        check((64 & InputBits.DEFEND) == 0, "defend is no longer bit 6");
        check(InputBits.spriteSkill(1 << 7) == 0, "sprite skill is no longer bits 7-8");
        check((56 & InputBits.WEAPON_SLOT_MASK) != 56, "the weapon slot is no longer 56");
        check((1024 & InputBits.DODGE) == 0, "dodge is no longer bit 10");

        System.out.println("InputBitsTest passed");
    }
}
