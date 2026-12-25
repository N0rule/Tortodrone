package org.tortodrone.core.world;

import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;

/** The native mineral a knight carries in equipment slot 5.
 *
 * <p>A lift equips the {@code MetaMineral} deposit item itself, not a persistent level item. The
 * item's model is the equipped mineral mesh; the actor model is the standing drop's mesh. The
 * deposited inventory item is only granted when the mission settles.
 */
public record MineralCarry(String config, String nameKey, String inventory, String color, int size, int count) {
    public MineralCarry {
        if (size < 1 || size > 4) throw new IllegalArgumentException("Invalid mineral size");
        if (count < 1) throw new IllegalArgumentException("Invalid mineral count");
    }

    /** {@code Mineral/Base}'s {@code Model}: the standing actor's mineral mesh. */
    public StarterCatalog.Model actorModel() {
        return new StarterCatalog.Model("item/live/mineral/model.dat", Map.of("Color", color, "Mesh", "mesh" + size));
    }

    /** {@code MetaMineral.a}'s {@code Material}: the mesh drawn on the carrying knight. */
    public StarterCatalog.Model itemModel() {
        return new StarterCatalog.Model(
                "item/live/mineral/model_equipped.dat", Map.of("Color", color, "Model", "mesh" + size));
    }

    /** {@code Mineral/Description}: the deposit's own inventory name. */
    public StarterCatalog.Model description() {
        return new StarterCatalog.Model("Mineral/Description", Map.of("Name", nameKey));
    }
}
