package org.tortodrone.server.network;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.WireTypes;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;

/** Social service requests (friends, party suggestions, joins, party finder and unfriend), the
 *  empty feed answer and event-log telemetry for one connection. Join travel is here; the
 *  session only lends narrow state accessors and its forced-travel tail. */
final class FriendHandler {
    private final WorldSession session;
    private final SessionResponder responder;

    FriendHandler(WorldSession session) {
        this.session = session;
        this.responder = session.responder();
    }

    private List<SessionCodec.FriendView> publishedFriends = List.of();
    private volatile boolean lookingForGroup;
    private volatile int lookingForGroupDifficulty = -1;
    private volatile boolean lookingForGroupAnyLanguage;

    synchronized void refresh(
            WorldStatePoller.Registration registration,
            org.tortodrone.storage.FriendStore.Snapshot snapshot,
            Map<Integer, SessionPresence.FriendPresence> online)
            throws IOException {
        if (session.isClosed()
                || !session.selected()
                || registration != null && session.runtime().persistence() != registration) return;
        var profile = session.currentProfile();
        if (snapshot.authentication().getOrDefault(profile.worldId(), -1L) != session.authRevision())
            throw new IOException("Knight or account changed; reconnect");
        if (snapshot.revisions().getOrDefault(profile.worldId(), -1L) < profile.revision()) return;
        var next = snapshot.lists().getOrDefault(profile.worldId(), List.of()).stream()
                .map(p -> new SessionCodec.FriendView(
                        p.world(),
                        p.name(),
                        p.color(),
                        online.containsKey(p.world()) ? online.get(p.world()).location() : null,
                        p.lastSession(),
                        online.containsKey(p.world()) ? online.get(p.world()).zone() : 0,
                        online.containsKey(p.world()) ? online.get(p.world()).instance() : 0))
                .toList();
        if (!next.equals(publishedFriends)) {
            var previous = publishedFriends;
            responder.send(() -> responder.codec().friends(responder.oid(), previous, next));
            publishedFriends = next;
        }
    }

    /** Native method 4: publish the party-finder flag; matchmaking itself is not implemented. */
    void setLookingForGroup(boolean enabled, org.tortodrone.core.wire.EnumValue difficulty) throws IOException {
        synchronized (session) {
            if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
            try {
                session.charactersStore()
                        .worldProfile(
                                session.selectedKnight().name(), session.authRevision(), session.currentProfile());
            } catch (CharacterStore.Refused refused) {
                throw new IOException("Knight changed; reconnect", refused);
            }
            if ((session.currentProfile().progress().progressFlags() & 4) == 0)
                throw new IOException("m.internal_error");
            lookingForGroupDifficulty = enabled && difficulty != null ? difficulty.ordinal() : -1;
            // The current marshaller no longer sends the old party_with_any preference.
            lookingForGroupAnyLanguage = false;
            lookingForGroup = enabled;
            if (session.sessionLog().debugEnabled())
                session.sessionLog()
                        .debug("Party finder " + (enabled ? "enabled" : "disabled") + "; difficulty="
                                + lookingForGroupDifficulty + "; anyLanguage=" + lookingForGroupAnyLanguage);
            responder.send(() -> responder.codec().lookingForGroup(responder.oid(), enabled));
        }
    }

    boolean lookingForGroup() {
        return lookingForGroup;
    }

    boolean invocation(SessionDecoder.Invocation request) throws IOException {
        int method = request.method();
        // The friend service shares service 12 with scene chat. Scene chat addresses the scene
        // object (not the global invocation object), so anything without the global oid is not a
        // friend request and must fall through to the chat dispatcher instead of being rejected.
        // Current SocialMarshaller: 1 request, 2 party suggestions, 3 join friend, 4 join secret,
        // 5 join a suggestion, 6 looking-for-group, 8 unfriend, 7 the invitation response.
        if (request.oid() != SessionCodec.INVOCATION_OID
                || request.service() != SessionCodec.SOCIAL_SERVICE
                || !Set.of(1, 2, 3, 4, 5, 6, 8).contains(method)) return false;
        var args = request.arguments();
        boolean result = method == 2;
        if (args.isEmpty()
                || !(args.getLast() instanceof SessionDecoder.Listener listener)
                || !listener.type()
                        .equals(WireTypes.LISTENER_PREFIX + (result ? "ResultMarshaller" : "ConfirmMarshaller")))
            throw new SessionDecoder.Rejected("Invalid friend-list listener");
        boolean valid = switch (method) {
            case 1 ->
                args.size() == 4
                        && args.get(0) instanceof String
                        && args.get(1) instanceof String
                        && args.get(2) instanceof String;
            case 2 ->
                args.size() == 3
                        && args.get(0) instanceof Integer
                        && args.get(1) instanceof List<?> names
                        && names.size() <= 256;
            // joinSuggestion: the row's PartyKey, decoded as its two declared fields.
            case 5 -> args.size() == 2 && args.get(0) instanceof SessionDecoder.PartyKey;
            case 3, 8 -> args.size() == 2 && args.get(0) instanceof String;
            // joinOrSpectate: the secret is PlayerObject.Nq(), spectate is carried but unobserved.
            case 4 -> args.size() == 3 && args.get(0) instanceof String && args.get(1) instanceof Boolean;
            // setLookingForGroup: current build sends only the inverted toggle and difficulty.
            case 6 ->
                args.size() == 3
                        && args.get(0) instanceof Boolean
                        && (args.get(1) == null
                                || args.get(1) instanceof org.tortodrone.core.wire.EnumValue e
                                        && e.type().equals(WireTypes.DIFFICULTY));
            default -> false;
        };
        if (!valid) throw new SessionDecoder.Rejected("Invalid friend-list arguments");
        try {
            if (result) {
                // The Activities feed asks for joinable parties and names the leaders it already
                // shows, so the answer must not repeat them. The client fills up to eleven rows.
                var excluded = new java.util.HashSet<String>();
                for (var name : (List<?>) args.get(1)) if (name instanceof String text) excluded.add(text);
                var rows = session.sceneRegistry().lobbySuggestions(11).stream()
                        .filter(row -> !excluded.contains(row.leader()))
                        .toList();
                responder.send(() -> responder.codec().partySuggestions(responder.oid(), listener.requestId(), rows));
                return true;
            }
            switch (method) {
                case 3 -> joinFriend((String) args.get(0));
                case 4 -> joinBySecret((String) args.get(0), (Boolean) args.get(1));
                case 5 -> joinSuggestion((SessionDecoder.PartyKey) args.get(0));
                case 6 ->
                    session.setLookingForGroup((Boolean) args.get(0), (org.tortodrone.core.wire.EnumValue) args.get(1));
                case 8 -> removeFriend((String) args.get(0));
                default -> requestFriend((String) args.get(0), (String) args.get(1), (String) args.get(2));
            }
            responder.confirmed(listener.requestId());
        } catch (org.tortodrone.character.CharacterStore.Refused | IOException refused) {
            responder.failure(listener.requestId(), refused.getMessage());
        }
        return true;
    }

    private static String friendUnjoinable(String name) {
        return "%social:m.friend_unjoinable|~" + name;
    }
    /** Native method 3 in the current build: relationship-authorized travel, rechecked after the peer is captured. */
    private void joinFriend(String name) throws IOException {
        int target;
        synchronized (session) {
            requireFriendReady();
            target = friendNamed(name);
        }
        var peer = SessionDirectory.activeSession(target);
        if (peer == null || peer == session || !session.sameWorld(peer)) throw new IOException(friendUnjoinable(name));
        // Like archive joinPlayerInstance: capture the ready target, then transfer on the
        // caller. Never acquire both session monitors; recheck presence before departure.
        var location = peer.adminHandler().location();
        var presence = peer.friendPresenceValue();
        var peerMember = peer.partyMemberSnapshot();
        synchronized (session) {
            requireFriendReady();
            if (friendNamed(name) != target
                    || !peer.friendOnlineValue()
                    || !peer.responder().open()
                    || presence != peer.friendPresenceValue()
                    || location.scene().oid() != presence.instance()) throw new IOException(friendUnjoinable(name));
            if (location.scene().map().town()) {
                if (session.currentScene() != location.scene())
                    session.adminHandler().travel(location);
                return;
            }
            followIntoInterior(location, peerMember, true);
        }
    }
    /** Native method 5: join the Activities party finder row the player clicked. The key's node is
     *  null for this single server, like the party-invite notification, so the party OID selects it. */
    private void joinSuggestion(SessionDecoder.PartyKey key) throws IOException {
        var member = session.partyMember();
        if (member == null || !session.matchmakingReady()) throw new IOException("m.internal_error");
        int worldId = session.currentProfile().worldId();
        var lobby = session.sceneRegistry().joinLobby(key.partyOid(), worldId, member);
        if (lobby == null)
            throw new IOException(
                    session.sceneRegistry().parties().exists(key.partyOid()) ? "m.party_full" : "m.party_dissolved");
        try {
            // Announce the new party identity while this counts as a travel, so the queued party
            // refresh cannot see a changed party during the pending lobby move and send the
            // knight back to a safe town before the lobby portal completes.
            session.refreshPartyForTravel();
            if (!session.enterPartyMission(new org.tortodrone.core.party.PartyView.MissionStart(
                    lobby.run().partyOid(), lobby.oid(), lobby.run().entrance())))
                throw new IOException("m.internal_error");
        } catch (IOException | RuntimeException failed) {
            session.sceneRegistry().parties().abandon(member);
            session.sceneRegistry().release(lobby, worldId);
            if (failed instanceof IOException io) throw io;
            throw new IOException("m.internal_error", failed);
        }
    }

    /** Native method 3: the per-session join secret authorizes travel without a friendship. */
    private void joinBySecret(String secret, boolean spectate) throws IOException {
        synchronized (session) {
            requireFriendReady();
        }
        int comma = secret.lastIndexOf(',');
        if (comma < 1 || secret.length() - comma - 1 != 16) throw new IOException("%social:m.internal_error");
        long claimed;
        try {
            claimed = Long.parseUnsignedLong(secret.substring(comma + 1), 16);
        } catch (NumberFormatException invalid) {
            throw new IOException("%social:m.internal_error");
        }
        String name = secret.substring(0, comma);
        if (name.equalsIgnoreCase(session.selectedKnight().name())) throw new IOException("%social:m.friend_self");
        var candidates = SessionDirectory.activeSessions().stream()
                .filter(s ->
                        s.friendOnlineValue() && !!s.responder().open() && s.hasWorldStorage() && session.sameWorld(s))
                .toList();
        WorldSession peer = null;
        int target = 0;
        for (var candidate : candidates) {
            int world = candidate.identityWorld(name);
            if (world != 0) {
                peer = candidate;
                target = world;
                break;
            }
        }
        // A forged secret must not learn whether the knight it names is joinable.
        if (peer == null || peer.externalSecret() != claimed) throw new IOException(friendUnjoinable(name));
        // Neither shipped 2026 sender sets spectate; the archive refuses a spectator through
        // joinability anyway, so the flag is carried and has no separate destination here.
        if (spectate && session.sessionLog().debugEnabled())
            session.sessionLog().debug("joinOrSpectate arrived with spectate=true; joining as usual");
        var location = peer.adminHandler().location();
        var presence = peer.friendPresenceValue();
        var peerMember = peer.partyMemberSnapshot();
        synchronized (session) {
            requireFriendReady();
            if (peer != SessionDirectory.activeSession(target)
                    || !peer.friendOnlineValue()
                    || !peer.responder().open()
                    || presence != peer.friendPresenceValue()
                    || location.scene().oid() != presence.instance()) throw new IOException(friendUnjoinable(name));
            if (location.scene().map().town()) {
                if (session.currentScene() != location.scene())
                    session.adminHandler().travel(location);
                return;
            }
            followIntoInterior(location, peerMember, friendsWithParty(peerMember));
        }
    }
    /** A secret proves consent to travel, not friendship; private parties still admit friends of a member. */
    private boolean friendsWithParty(org.tortodrone.world.PartyRegistry.Member member) throws IOException {
        var view = session.sceneRegistry().parties().view(member);
        var friends = session.charactersStore()
                .services()
                .friends()
                .list(
                        session.charactersStore().accountId(),
                        session.selectedKnight().id(),
                        session.authRevision());
        return view.members().stream()
                .anyMatch(p -> p.worldId() != session.currentProfile().worldId()
                        && friends.stream().anyMatch(f -> f.world() == p.worldId()));
    }
    /** Follows a friend into a shared Training party room or an open mission lobby, rolling the
     *  party seat back if travel fails. A mission lobby has its own per-party place, so it is
     *  entered through the run instance instead of an admin travel to a map id. */
    private void followIntoInterior(
            AdminHandler.AdminLocation location, org.tortodrone.world.PartyRegistry.Member peerMember, boolean friend)
            throws IOException {
        boolean joined = false;
        try {
            joined = session.sceneRegistry().parties().joinParty(session.partyMember(), peerMember, friend);
            session.refreshPartyForTravel();
            var scene = location.scene();
            if (scene.hasMission()) {
                if (!scene.missionLobby()) throw new IOException("That party is in a mission");
                session.sceneRegistry().admitRun(scene, session.currentProfile().worldId(), session.partyMember());
                if (!session.enterPartyMission(new org.tortodrone.core.party.PartyView.MissionStart(
                        scene.run().partyOid(), scene.oid(), scene.run().entrance())))
                    throw new IOException("m.internal_error");
                return;
            }
            if (session.currentScene() != scene) session.adminHandler().travel(location);
        } catch (IOException | RuntimeException failed) {
            if (joined)
                try {
                    session.sceneRegistry().parties().abandon(session.partyMember());
                } catch (IOException ignored) {
                }
            if (failed instanceof IOException io) throw io;
            throw new IOException("m.internal_error", failed);
        }
    }

    private void requireFriendReady() throws IOException {
        if (session.isClosed()
                || !session.selected()
                || !session.sceneEntered()
                || !session.sceneSubscribed()
                || session.sceneTravelPending()
                || session.deferredMovePending()) throw new IOException("Enter a scene first");
        try {
            session.charactersStore()
                    .worldProfile(session.selectedKnight().name(), session.authRevision(), session.currentProfile());
        } catch (CharacterStore.Refused refused) {
            throw new IOException("Knight changed; reconnect", refused);
        }
    }

    private int friendNamed(String name) throws IOException {
        return session
                .charactersStore()
                .services()
                .friends()
                .list(
                        session.charactersStore().accountId(),
                        session.selectedKnight().id(),
                        session.authRevision())
                .stream()
                .filter(p -> p.name().equalsIgnoreCase(name))
                .mapToInt(org.tortodrone.storage.FriendStore.Peer::world)
                .findFirst()
                .orElseThrow(() -> new IOException("m.internal_error"));
    }

    /** Stock social edits (request/unfriend) need only a selected knight; joins still travel. */
    private void requireCurrent() throws IOException {
        if (session.isClosed() || !session.selected()) throw new IOException("m.internal_error");
        try {
            session.charactersStore().worldProfile(session.selectedKnight().name(), session.authRevision());
        } catch (CharacterStore.Refused refused) {
            throw new IOException("Knight changed; reconnect", refused);
        }
    }

    void removeFriend(String name) throws IOException, CharacterStore.Refused {
        synchronized (session) {
            requireCurrent();
            var friends = session.charactersStore().services().friends();
            friends.remove(
                    session.charactersStore().accountId(),
                    session.selectedKnight().id(),
                    session.authRevision(),
                    name);
            session.applyProfile(session.charactersStore()
                    .worldProfile(session.selectedKnight().name(), session.authRevision(), session.currentProfile()));
            session.refreshFriends(
                    null,
                    friends.snapshot(),
                    SessionDirectory.friendPresence(session.charactersStore().worldStorageId()));
        }
    }

    void requestFriend(String name, String message, String response) throws IOException, CharacterStore.Refused {
        synchronized (session) {
            requireCurrent();
            var friends = session.charactersStore().services().friends();
            if (!session.chatRate().allow(System.nanoTime()))
                throw new IOException("Please slow down before sending another friend request");
            friends.request(
                    session.charactersStore().accountId(),
                    session.selectedKnight().id(),
                    session.authRevision(),
                    name,
                    message,
                    response);
        }
    }

    /** Current FeedMarshaller method one; no feed is stored yet, so a bounded empty list is honest. */
    boolean feedInvocation(SessionDecoder.Invocation request) throws IOException {
        if (request.oid() != SessionCodec.INVOCATION_OID
                || request.service() != SessionCodec.FEED_SERVICE
                || request.method() != 1) return false;
        var args = request.arguments();
        if (args.size() != 3
                || !(args.get(0) instanceof Boolean)
                || !(args.get(1) instanceof Long)
                || !(args.getLast() instanceof SessionDecoder.Listener listener)
                || !listener.type().equals(WireTypes.RESULT_LISTENER))
            throw new SessionDecoder.Rejected("Invalid feed request");
        responder.send(() -> responder.codec().invocationResult(responder.oid(), listener.requestId(), List.of()));
        return true;
    }

    /** Current EventLogMarshaller methods; view telemetry has no gameplay effect. */
    boolean eventLogInvocation(SessionDecoder.Invocation request) throws IOException {
        if (request.oid() != SessionCodec.INVOCATION_OID || request.service() != SessionCodec.EVENT_LOG_SERVICE)
            return false;
        int method = request.method();
        var args = request.arguments();
        if (method == 1) {
            if (args.size() != 3
                    || !(args.get(0) instanceof org.tortodrone.core.wire.EnumValue event)
                    || !event.type().equals("com.threerings.projectx.client.EventLogService$EventHubEntry")
                    || !(args.get(1) instanceof Integer)
                    || !(args.get(2) instanceof String)) throw new SessionDecoder.Rejected("Invalid event log entry");
            return true;
        }
        if (method == 2) {
            if (!args.isEmpty()) throw new SessionDecoder.Rejected("Invalid event log request");
            return true;
        }
        return false;
    }
}
