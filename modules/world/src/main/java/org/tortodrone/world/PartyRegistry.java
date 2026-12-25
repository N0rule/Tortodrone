package org.tortodrone.world;

import java.io.IOException;
import java.util.*;
import java.util.function.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.party.PartyView;
import org.tortodrone.core.party.PartyView.Chat;
import org.tortodrone.core.party.PartyView.Event;
import org.tortodrone.core.party.PartyView.Invitation;
import org.tortodrone.core.party.PartyView.Participant;
import org.tortodrone.core.party.PartyView.Refresh;
import org.tortodrone.core.party.PartyView.View;
import org.tortodrone.core.world.SceneChat;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.core.world.SceneStatus;

/** Transient, session-bound parties. Endpoints only enqueue work; they never perform network I/O. */
public final class PartyRegistry {
    /** Admission cap from config/server.yml; the encoder still advertises {@link PartyView#CAPACITY}. */
    private int capacity = org.tortodrone.core.config.ServerSettings.DEFAULT_PARTY_MAX_PLAYERS;

    /** Bound one player party to the configured maximum; the client renders whoever joins. */
    public synchronized void capacity(int value) {
        if (value < 1 || value > PartyView.MAX_CAPACITY)
            throw new IllegalArgumentException("Party capacity must be from 1 to " + PartyView.MAX_CAPACITY);
        capacity = value;
    }

    public final class Member implements AutoCloseable {
        public final int playerOid, worldId;
        private Knight knight;
        private WorldProfile profile;
        private SceneHealth.State health = new SceneHealth.State(1, 1, 0);
        private SceneStatus.State status = SceneStatus.State.NORMAL;
        private float heat;
        private final Consumer<Event> endpoint;
        private Party party;
        private int order;
        private boolean town = true;

        private Member(int oid, Knight knight, WorldProfile profile, Consumer<Event> endpoint) {
            playerOid = oid;
            worldId = profile.worldId();
            this.knight = knight;
            this.profile = profile;
            this.endpoint = endpoint;
        }
        /**
         * A disconnected player keeps a rejoin claim for a short grace window. Training groups
         * are automatic matchmaking, not a player party, so they release the seat immediately.
         */
        @Override
        public void close() {
            synchronized (PartyRegistry.this) {
                if (!online.remove(worldId, this)) return;
                invalidate(this);
                var old = party;
                if (old == null) return;
                old.members.remove(this);
                old.revision++;
                this.party = null;
                if (old.members.isEmpty()) training.remove(old);
                if (!old.automatic) detached.put(worldId, new Detached(old, clock.getAsLong() + reconnectGraceNanos));
                if (!old.members.isEmpty()) publish(old);
            }
        }
    }

    private static final class Party {
        final int oid;
        long revision;
        int nextOrder;
        boolean shared, automatic;
        boolean inviteOnly, allowFriends, allowGuild;
        /** The board mode of the run this party committed to, or null before a mission. */
        org.tortodrone.core.mission.MissionRun.Mode missionMode;
        /** True while the party still admits matchmaking joins in its pre-mission lobby. */
        boolean lobbyOpen;

        final LinkedHashSet<Member> members = new LinkedHashSet<>();

        Party(int oid) {
            this.oid = oid;
        }
    }

    private record Invite(Member target, Member sender, Party party, long expires) {}

    private record Detached(Party party, long expires) {}

    /** Default rejoin window; config/server.yml overrides it through the registry. */
    private static final long RECONNECT_GRACE_NANOS = 120_000_000_000L;

    private final Map<Integer, Member> online = new HashMap<>();
    private final Map<Integer, Detached> detached = new HashMap<>();
    private final LinkedHashSet<Party> training = new LinkedHashSet<>();
    private final Map<Member, Map<Integer, Invite>> invitations = new HashMap<>();
    private final LongSupplier clock;
    private final long reconnectGraceNanos;
    private int nextOid = 1_600_000_000;

    public PartyRegistry() {
        this(System::nanoTime);
    }

    public PartyRegistry(LongSupplier clock) {
        this(clock, RECONNECT_GRACE_NANOS);
    }

    public PartyRegistry(LongSupplier clock, long reconnectGraceNanos) {
        this.clock = Objects.requireNonNull(clock);
        if (reconnectGraceNanos < 0) throw new IllegalArgumentException("Invalid reconnect grace");
        this.reconnectGraceNanos = reconnectGraceNanos;
    }

    public synchronized Member join(int oid, Knight knight, WorldProfile profile, Consumer<Event> endpoint)
            throws IOException {
        purge();
        if (online.containsKey(profile.worldId())) throw new IOException("Knight already has a party session");
        var member = new Member(oid, knight, profile, Objects.requireNonNull(endpoint));
        online.put(member.worldId, member);
        var prior = detached.remove(member.worldId);
        if (prior != null && prior.party().members.size() < capacity) {
            var party = prior.party();
            member.party = party;
            member.order = party.nextOrder++;
            party.members.add(member);
            party.revision++;
            publish(party);
        } else solo(member);
        return member;
    }

    private void purge() {
        long now = clock.getAsLong();
        detached.values().removeIf(claim -> now >= claim.expires());
    }

    private void solo(Member member) {
        if (nextOid == Integer.MAX_VALUE) throw new IllegalStateException("Party identity space exhausted");
        var p = new Party(nextOid++);
        p.members.add(member);
        member.party = p;
        member.order = p.nextOrder++;
        member.endpoint.accept(new Refresh());
    }
    /** Public Training groups have no player-controlled leader or invitation rights. */
    public synchronized void enterTraining(Member member) throws IOException {
        require(member);
        if (member.party.shared) return;
        var target = training.stream()
                .filter(p -> p.members.size() < PartyView.CAPACITY)
                .findFirst()
                .orElse(null);
        invalidate(member);
        remove(member, false);
        if (target == null) {
            solo(member);
            target = member.party;
            target.shared = target.automatic = true;
            training.add(target);
        } else {
            member.party = target;
            member.order = target.nextOrder++;
            target.members.add(member);
            target.revision++;
        }
        publish(target);
    }

    public synchronized void leaveTraining(Member member) throws IOException {
        require(member);
        if (!member.party.automatic) return;
        remove(member, true);
    }
    /** Tutorial gates create one private seat; they never borrow a social/training group. */
    public synchronized void enterTutorial(Member member) throws IOException {
        enterSoloGate(member, "The tutorial requires a private solo party");
    }

    public synchronized void enterOpening(Member member) throws IOException {
        enterSoloGate(member, "Opening missions currently require a private solo party");
    }

    /** Pin the party through a mission start: solo attempts keep one seat, private/create
     *  attempts admit the whole current party and keep their join settings for the run. */
    public synchronized <T> T missionGate(
            Member member, int oid, org.tortodrone.core.mission.MissionRun.Mode mode, GateTransaction<T> transaction)
            throws IOException {
        require(member);
        var party = member.party;
        if (party.oid != oid) throw new IOException("Party membership changed");
        if (party.automatic) throw new IOException("Training groups cannot start missions");
        if (mode == org.tortodrone.core.mission.MissionRun.Mode.SOLO && party.members.size() != 1)
            throw new IOException("Missions need a solo party; leave your party first");
        return transaction.commit();
    }

    /** The current members of the party about to enter one shared mission, or a refusal. */
    public synchronized List<Member> missionMembers(
            Member member, int oid, org.tortodrone.core.mission.MissionRun.Mode mode) throws IOException {
        require(member);
        var party = member.party;
        if (party.oid != oid) throw new IOException("Party membership changed");
        if (party.automatic) throw new IOException("Training groups cannot start missions");
        if (mode == org.tortodrone.core.mission.MissionRun.Mode.SOLO && party.members.size() != 1)
            throw new IOException("Missions need a solo party; leave your party first");
        for (var candidate : party.members)
            if (!candidate.town || candidate.health.current() <= 0)
                throw new IOException("Every party member must be healthy and in town");
        return List.copyOf(party.members);
    }

    /** Mark the party as committed to one mission instance; the mode fixes the join policy. */
    public synchronized void enterMission(Member member, int oid, org.tortodrone.core.mission.MissionRun.Mode mode)
            throws IOException {
        require(member);
        var party = member.party;
        if (party.oid != oid) throw new IOException("Party membership changed");
        if (mode == org.tortodrone.core.mission.MissionRun.Mode.SOLO) {
            enterSoloGate(member, "Missions need a solo party; leave your party first");
            return;
        }
        invalidate(member);
        party.shared = true;
        party.missionMode = mode;
        party.lobbyOpen = mode != org.tortodrone.core.mission.MissionRun.Mode.SOLO;
        if (mode == org.tortodrone.core.mission.MissionRun.Mode.PRIVATE) {
            party.inviteOnly = true;
            party.allowFriends = party.allowGuild = true;
        } else {
            // The board's public choice is "Create Public Party": any member may invite and the
            // lobby stays open until the party descends. Only a leader's later change closes it.
            party.inviteOnly = false;
            party.allowFriends = party.allowGuild = true;
        }
        party.revision++;
        publish(party);
    }

    /** The lobby is closed once any member's elevator leaves it; late joins would miss the run. */
    public synchronized void lockLobby(int partyOid) {
        var party = findParty(partyOid);
        if (party != null) party.lobbyOpen = false;
    }

    /** Whether a party with this OID still has an online member. */
    public synchronized boolean exists(int partyOid) {
        return findParty(partyOid) != null;
    }

    private Party findParty(int partyOid) {
        for (var member : online.values()) {
            var party = member.party;
            if (party != null && party.oid == partyOid) return party;
        }
        return null;
    }

    /** Queue the shared mission start to every other member; each session travels itself. */
    public synchronized void beginMission(
            Member leader, int oid, int instanceOid, org.tortodrone.core.world.ScenePortals.Entrance entrance)
            throws IOException {
        require(leader);
        var party = leader.party;
        if (party.oid != oid) throw new IOException("Party membership changed");
        for (var member : party.members)
            if (member != leader)
                member.endpoint.accept(
                        new org.tortodrone.core.party.PartyView.MissionStart(oid, instanceOid, entrance));
    }

    private void enterSoloGate(Member member, String error) throws IOException {
        require(member);
        var party = member.party;
        if (party.automatic || party.members.size() != 1) throw new IOException(error);
        // An offline social peer must not regain this now-private tutorial seat.
        detached.values().removeIf(claim -> claim.party == party);
        party.missionMode = org.tortodrone.core.mission.MissionRun.Mode.SOLO;
        party.lobbyOpen = false;
        if (party.inviteOnly && !party.allowFriends && !party.allowGuild && !party.shared) return;
        invalidate(member);
        party.inviteOnly = true;
        party.allowFriends = party.allowGuild = party.shared = false;
        party.revision++;
        publish(party);
    }

    private void require(Member member) throws IOException {
        if (member == null || online.get(member.worldId) != member)
            throw new IOException("Party session is no longer current");
    }

    public synchronized View view(Member member) throws IOException {
        purge();
        require(member);
        return view(member.party);
    }

    private View view(Party party) {
        return new View(
                party.oid,
                party.revision,
                party.members.stream()
                        .map(m -> new Participant(
                                m.playerOid, m.worldId, m.order, m.knight, m.profile, m.health, m.status, m.heat))
                        .toList(),
                party.automatic,
                party.inviteOnly,
                party.allowFriends,
                party.allowGuild);
    }

    public synchronized int owner(Member member, int world) throws IOException {
        require(member);
        if (member.worldId != world) throw new IOException("Foreign party owner");
        return member.party.shared ? member.party.oid : 0;
    }

    public synchronized boolean owns(Member member, int oid) {
        return member != null && online.get(member.worldId) == member && member.party.oid == oid;
    }

    @FunctionalInterface
    public interface ReviveTransaction<T> {
        T commit(int targetWorld) throws IOException;
    }

    @FunctionalInterface
    public interface GateTransaction<T> {
        T commit() throws IOException;
    }
    /** Pin an exact solo party through a scene/storage operation; callback must not perform network I/O. */
    public synchronized <T> T soloGate(Member member, int oid, GateTransaction<T> transaction) throws IOException {
        require(member);
        if (member.party.oid != oid || member.party.automatic || member.party.members.size() != 1)
            throw new IOException("Opening mission party changed");
        return transaction.commit();
    }
    /** Pin both current party memberships through the authenticated revive transaction. */
    public synchronized <T> T revive(Member payer, int oid, String name, ReviveTransaction<T> transaction)
            throws IOException {
        require(payer);
        if (payer.party.oid != oid) throw new IOException("m.no_revive");
        var target = payer.party.members.stream()
                .filter(m -> m.knight.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IOException("m.no_revive"));
        return transaction.commit(target.worldId);
    }

    public synchronized void state(
            Member member,
            Knight knight,
            WorldProfile profile,
            SceneHealth.State health,
            SceneStatus.State status,
            boolean town)
            throws IOException {
        state(member, knight, profile, health, status, town, 0);
    }

    public synchronized void state(
            Member member,
            Knight knight,
            WorldProfile profile,
            SceneHealth.State health,
            SceneStatus.State status,
            boolean town,
            float heat)
            throws IOException {
        require(member);
        if (!Float.isFinite(heat) || heat < 0 || heat > 1_000_000) throw new IOException("Invalid floor heat");
        boolean changed = !member.knight.equals(knight)
                || !member.profile.equals(profile)
                || !member.health.equals(health)
                || !member.status.equals(status)
                || member.heat != heat;
        member.knight = knight;
        member.profile = profile;
        member.health = health;
        member.status = status;
        member.heat = heat;
        member.town = town;
        if (changed) publish(member.party);
    }

    public synchronized void invite(Member sender, String name) throws IOException {
        require(sender);
        var party = sender.party;
        if (party.automatic) throw new IOException("Training groups do not allow invitations");
        // Native PartyObject.cj: a locked party admits only its leader's invitations, while an
        // open party lets every member invite (wiki: "If the leader allows it, any party member
        // can invite knights").
        if (party.inviteOnly && party.members.iterator().next() != sender)
            throw new IOException("Only the party leader can invite");
        if (party.members.size() >= capacity) throw new IOException("The party is full");
        var target = online.values().stream()
                .filter(m -> m.knight.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IOException("That knight is not online"));
        if (target.party == party) throw new IOException("That knight is already in your party");
        if (target.party.members.size() != 1) throw new IOException("That knight is already in another party");
        var pending = invitations.computeIfAbsent(target, k -> new HashMap<>());
        if (pending.size() >= 8 && !pending.containsKey(party.oid))
            throw new IOException("That knight has too many pending invitations");
        var invitation = new Invite(target, sender, party, clock.getAsLong() + 60_000_000_000L);
        pending.put(party.oid, invitation);
        target.endpoint.accept(new Invitation(
                party.oid,
                party.members.stream().map(m -> m.knight.name()).toList(),
                new ArrayList<>(party.members).indexOf(sender),
                true));
    }

    /** Answer an invitation; an accepted target returns the inviter whose instance it follows. */
    public synchronized Member respond(Member target, String key, int response) throws IOException {
        require(target);
        if (response != 0 && response != 1) throw new IOException("Invalid party invitation response");
        var pending = invitations.get(target);
        Invite invite = pending == null
                ? null
                : pending.values().stream()
                        .filter(i -> key.equals("PARTY_INV:" + i.party.oid))
                        .findFirst()
                        .orElse(null);
        if (invite == null) throw new IOException("This party invitation is no longer available");
        pending.remove(invite.party.oid);
        target.endpoint.accept(new Invitation(invite.party.oid, List.of(), 0, false));
        if (response == 0) return null;
        if (clock.getAsLong() >= invite.expires
                || online.get(invite.sender.worldId) != invite.sender
                || invite.sender.party != invite.party
                || invite.party.inviteOnly && invite.party.members.iterator().next() != invite.sender
                || target.party.members.size() != 1
                || invite.party.members.size() >= capacity)
            throw new IOException("This party invitation has expired or is no longer valid");
        invalidate(target);
        remove(target, false);
        target.party = invite.party;
        target.order = invite.party.nextOrder++;
        invite.party.members.add(target);
        invite.party.shared = true;
        invite.party.revision++;
        publish(invite.party);
        return invite.sender;
    }

    public synchronized void boot(Member caller, String name) throws IOException {
        require(caller);
        var party = caller.party;
        if (party.automatic) {
            if (!caller.knight.name().equalsIgnoreCase(name))
                throw new IOException("Training groups have no player leader");
            remove(caller, true);
            return;
        }
        var target = party.members.stream()
                .filter(m -> m.knight.name().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IOException("That knight is not in your party"));
        if (target != caller && party.members.iterator().next() != caller)
            throw new IOException("Only the party leader can remove members");
        invalidate(target);
        remove(target, true);
    }
    /** Method 2 on the walk-in party service: a friend follows a party member into a shared party room. */
    public synchronized boolean joinParty(Member joiner, Member target, boolean friend) throws IOException {
        require(joiner);
        require(target);
        var party = target.party;
        if (party == joiner.party) return false;
        if (!party.shared) throw new IOException("That knight is not in a joinable party");
        if (party.members.size() >= capacity) throw new IOException("The party is full");
        if (party.inviteOnly && (!party.allowFriends || !friend)) throw new IOException("That party is invite only");
        var current = joiner.party;
        if (current.members.size() > 1 && !current.automatic) throw new IOException("Leave your current party first");
        invalidate(joiner);
        remove(joiner, false);
        joiner.party = party;
        joiner.order = party.nextOrder++;
        party.members.add(joiner);
        party.revision++;
        publish(party);
        return true;
    }

    /** The stock party finder row for an open public lobby: its leader, occupancy and privacy.
     *  Returns null once the party is closed, full or gone, so it can no longer be offered. */
    public synchronized Lobby lobby(int partyOid) {
        var party = findParty(partyOid);
        if (party == null || party.automatic || party.inviteOnly) return null;
        if (party.missionMode != org.tortodrone.core.mission.MissionRun.Mode.CREATE || !party.lobbyOpen) return null;
        if (party.members.size() >= capacity) return null;
        var leader = party.members.iterator().next();
        return new Lobby(party.oid, leader.knight.name(), party.members.size(), capacity);
    }

    /** A joinable public lobby as the finder shows it. */
    public record Lobby(int partyOid, String leader, int members, int limit) {}

    /** Matchmaking join: the board's "Join Party" admits the caller into one open public lobby.
     *  Only a party the board opened with {@code CREATE} and that has not descended qualifies. */
    public synchronized boolean joinOpenLobby(Member joiner, int partyOid) throws IOException {
        require(joiner);
        var party = findParty(partyOid);
        if (party == null || party == joiner.party) return false;
        if (party.inviteOnly) return false;
        if (party.missionMode != org.tortodrone.core.mission.MissionRun.Mode.CREATE || !party.lobbyOpen) return false;
        if (party.members.size() >= capacity) return false;
        var current = joiner.party;
        if (current.members.size() > 1 && !current.automatic) throw new IOException("Leave your current party first");
        invalidate(joiner);
        remove(joiner, false);
        joiner.party = party;
        joiner.order = party.nextOrder++;
        party.members.add(joiner);
        party.revision++;
        publish(party);
        return true;
    }

    /** Roll back a follow that could not complete its travel. */
    public synchronized void abandon(Member member) throws IOException {
        require(member);
        remove(member, true);
    }

    /** Open/private party controls; only the player leader owns them. */
    public synchronized void setInviteOnly(Member caller, boolean inviteOnly) throws IOException {
        requireLeader(caller);
        caller.party.inviteOnly = inviteOnly;
        caller.party.revision++;
        publish(caller.party);
    }

    public synchronized void setAllowFriends(Member caller, boolean allowFriends) throws IOException {
        requireLeader(caller);
        caller.party.allowFriends = allowFriends;
        caller.party.revision++;
        publish(caller.party);
    }

    public synchronized void setAllowGuild(Member caller, boolean allowGuild) throws IOException {
        requireLeader(caller);
        caller.party.allowGuild = allowGuild;
        caller.party.revision++;
        publish(caller.party);
    }

    private void requireLeader(Member caller) throws IOException {
        require(caller);
        var party = caller.party;
        if (party.automatic) throw new IOException("Training groups do not have party settings");
        if (party.members.iterator().next() != caller)
            throw new IOException("Only the party leader can change party settings");
    }

    private void remove(Member member, boolean replace) {
        var old = member.party;
        if (old == null) return;
        old.members.remove(member);
        old.revision++;
        if (old.members.isEmpty()) training.remove(old);
        member.party = null;
        if (!old.members.isEmpty()) publish(old);
        if (replace) solo(member);
    }

    private void invalidate(Member member) {
        for (var iterator = invitations.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            entry.getValue().values().removeIf(i -> {
                if (i.target == member || i.sender == member) {
                    i.target.endpoint.accept(new Invitation(i.party.oid, List.of(), 0, false));
                    return true;
                }
                return false;
            });
            if (entry.getValue().isEmpty()) iterator.remove();
        }
    }

    private void publish(Party party) {
        for (var m : party.members) m.endpoint.accept(new Refresh());
    }

    public synchronized void speak(Member sender, String text, byte mode) throws IOException {
        require(sender);
        text = SceneChat.validate(text);
        if (mode < 0 || mode > 3) throw new IOException("Unsupported party chat mode");
        var event = new Chat(sender.party.oid, new SceneChat.Message(sender.knight.name(), text, mode));
        for (var m : sender.party.members) m.endpoint.accept(event);
    }
}
