package org.tortodrone.core.character;

import java.util.List;
import org.tortodrone.core.character.WorldProfile.Slot;

/**
 * The stock kit every new knight owns.
 *
 * <p>These are native stock item configs: the character creator does not choose them and an
 * operator cannot swap them without the client showing a different starter weapon. They live in
 * one place so storage, presentation and console help cannot drift; the same items are defined
 * with their model arguments in {@code content/items/}.
 */
public final class StarterKit {
    public static final String SWORD = "Weapon/Sword/Proto Sword";
    public static final String GUN = "Weapon/Handgun/Proto Gun";
    public static final String SHIELD = "Gear/Shield/Proto Shield";

    /** Attached to the stock "skipped Rescue Camp" orientation letter. */
    public static final String BOMB = "Weapon/Bomb/Proto Bomb";

    public record Item(Slot slot, String config) {}

    public static final List<Item> ITEMS =
            List.of(new Item(Slot.SWORD, SWORD), new Item(Slot.GUN, GUN), new Item(Slot.SHIELD, SHIELD));

    private StarterKit() {}
}
