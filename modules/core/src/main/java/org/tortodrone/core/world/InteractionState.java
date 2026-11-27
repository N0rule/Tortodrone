package org.tortodrone.core.world;

import java.util.Set;
import org.tortodrone.core.character.StarterCatalog;

/** Native knight interaction prompt identifying one authoritative scene actor or native entry. */
public record InteractionState(int actorId, StarterCatalog.Model description, String action, String entryKey) {
    /** The native {@code ActionDesc} kinds the stock client's interaction wire carries. */
    public static final Set<String> ACTIONS = Set.of("Interact", "Talk", "Shop", "Lift", "Resurrect", "UnlockGold");

    public InteractionState {
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("Unsupported interaction action");
        if (entryKey != null && !entryKey.matches("[0-9]+"))
            throw new IllegalArgumentException("Invalid interaction entry key");
        if (actorId < 0) throw new IllegalArgumentException("Invalid interaction actor");
    }

    public InteractionState(int actorId, StarterCatalog.Model description, String action) {
        this(actorId, description, action, null);
    }

    public InteractionState(int actorId, StarterCatalog.Model description) {
        this(actorId, description, "Interact", null);
    }
}
