package org.tortodrone.core.party;

import java.util.List;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.mission.MissionRun;
import org.tortodrone.core.world.SceneChat;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.core.world.SceneStatus;

/** Party events and read views shared by the live registry and the wire codec. */
public final class PartyView {
    /** Value the party encoders put in {@code memberLimit}. The stock client lists every member it
     *  receives instead of clipping to this count: the graphical party scenario formed twenty
     *  knights and the HUD drew a row for each, overflowing the window rather than dropping rows. */
    public static final int CAPACITY = 8;

    /** Highest admission cap the server will accept. A larger party costs one published member row
     *  per knight and no client-side limit was measured, so this is a sanity bound, not a drawn one. */
    public static final int MAX_CAPACITY = 64;

    public sealed interface Event permits Refresh, Invitation, Chat, MissionStart {}

    public record Refresh() implements Event {}

    public record Invitation(int partyOid, List<String> names, int inviter, boolean add) implements Event {}

    public record Chat(int partyOid, SceneChat.Message message) implements Event {}

    /** The leader started one shared mission; the receiving session installs and travels itself. */
    public record MissionStart(int partyOid, int instanceOid, ScenePortals.Entrance entrance) implements Event {
        public MissionStart {
            if (partyOid < 1 || instanceOid < 1) throw new IllegalArgumentException("Invalid mission party");
            java.util.Objects.requireNonNull(entrance);
        }
    }

    public record Participant(
            int playerOid,
            int worldId,
            int order,
            Knight knight,
            WorldProfile profile,
            SceneHealth.State health,
            SceneStatus.State status,
            float heat) {
        public Participant(
                int playerOid,
                int worldId,
                int order,
                Knight knight,
                WorldProfile profile,
                SceneHealth.State health,
                SceneStatus.State status) {
            this(playerOid, worldId, order, knight, profile, health, status, 0);
        }

        public Participant {
            if (!Float.isFinite(heat) || heat < 0 || heat > 1_000_000)
                throw new IllegalArgumentException("Invalid floor heat");
        }
    }

    public record View(
            int oid,
            long revision,
            List<Participant> members,
            boolean automatic,
            boolean inviteOnly,
            boolean allowFriends,
            boolean allowGuild) {
        public View {
            members = List.copyOf(members);
        }
    }

    /** One open public lobby the stock Activities party finder may list and join.
     *
     * <p>The client's {@code PartySuggestion} carries the party key, the leader and the
     * {@code Whereabouts$Party} row (mission, difficulty, gate, depth, occupancy). The party key's
     * node is null, exactly like the party-invite notification, because this server is one node
     * and joins are matched by party OID. */
    public record Suggestion(
            int partyOid,
            String missionId,
            String difficulty,
            int gateId,
            int depth,
            int wedgeIndex,
            int members,
            int limit,
            String leader,
            int guildId,
            boolean inviteOnly) {
        public Suggestion {
            if (partyOid < 1 || missionId == null || missionId.isBlank() || leader == null || leader.isBlank())
                throw new IllegalArgumentException("Invalid party suggestion");
            if (!MissionRun.DIFFICULTIES.contains(difficulty))
                throw new IllegalArgumentException("Invalid party suggestion difficulty");
            if (gateId < 0 || depth < 0 || wedgeIndex < 0 || members < 1 || limit < 1 || guildId < 0)
                throw new IllegalArgumentException("Invalid party suggestion row");
        }

        /** The stock {@code DungeonCodes.Difficulty} ordinal carried by the suggestion. */
        public int band() {
            return MissionRun.DIFFICULTIES.indexOf(difficulty);
        }
    }

    private PartyView() {}
}
