package org.tortodrone.core.world;

import java.util.Set;
import org.tortodrone.core.character.StarterCatalog;

/** Native knight interaction prompt identifying one authoritative scene actor or native entry. */
public record InteractionState(int actorId, StarterCatalog.Model description, String action, String entryKey) {
    /** The native {@code ActionDesc} kinds the stock client's interaction wire carries. */
    public static final Set<String> ACTIONS = Set.of("Interact", "Talk", "Shop", "Lift", "Resurrect", "UnlockGold");
    /** Every controller command the server may force on a client. Each is dispatched by the
     *  installed client's own {@code forceClientAction} handler
     *  ({@code projectx.client.dv.a(Object, String, Object)}) and nothing else is sent: a command
     *  the client does not dispatch would be a dead string, so content and codecs share this set.
     *  {@code mission} is the Mission Lobby console's authored {@code Command} parameter. */
    public static final Set<String> CONTROLLER_COMMANDS =
            Set.of("forge", "show_arsenal_station", "auction", "new_mission", "mission");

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
