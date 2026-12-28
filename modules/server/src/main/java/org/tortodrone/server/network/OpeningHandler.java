package org.tortodrone.server.network;

import java.io.IOException;
import java.util.List;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.mission.MissionCatalog;
import org.tortodrone.core.mission.MissionRun;
import org.tortodrone.core.mission.OpeningGate;
import org.tortodrone.core.wire.EnumValue;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.world.SceneRegistry;

/** Native mission service for one connection: comlinks, exchange settlement, route preview and
 *  gate start. Validation and routing live here; the session owns travel, attachment and
 *  portal state, and storage commits before the forced move publishes. */
final class OpeningHandler {
    private final WorldSession session;
    private final SessionResponder responder;
    private MissionRun lastGateStart;
    private Short lastGateStartRequest;

    OpeningHandler(WorldSession session) {
        this.session = session;
        this.responder = session.responder();
    }

    boolean invocation(SessionDecoder.Invocation request) throws IOException {
        synchronized (session) {
            if (request.oid() != SessionCodec.INVOCATION_OID || request.service() != SessionCodec.MISSION_SERVICE)
                return false;
            var args = request.arguments();
            int method = request.method();
            if (method == 13) {
                if (args.size() != 1
                        || !(args.getFirst() instanceof java.util.Collection<?> values)
                        || values.size() > 128
                        || values.stream().anyMatch(v -> !(v instanceof org.tortodrone.core.wire.ConfigReference)))
                    throw new SessionDecoder.Rejected("Invalid mission crafting intent");
                return true; // Native no-listener operation; no unsupported item mutation.
            }
            boolean result = method == 4 || method == 7 || method == 8 || method == 12;
            if (args.isEmpty()
                    || !(args.getLast() instanceof SessionDecoder.Listener listener)
                    || !listener.type()
                            .equals(org.tortodrone.core.WireTypes.LISTENER_PREFIX
                                    + (result ? "ResultMarshaller" : "ConfirmMarshaller")))
                throw new SessionDecoder.Rejected("Invalid mission listener");
            boolean valid = switch (method) {
                case 1 -> args.size() == 3 && args.getFirst() instanceof String && args.get(1) instanceof long[];
                case 2 ->
                    args.size() == 6
                            && args.getFirst() instanceof String
                            && args.get(1) instanceof EnumValue band
                            && band.type().equals(org.tortodrone.core.WireTypes.DIFFICULTY)
                            && args.get(2) instanceof Boolean
                            && args.get(3) instanceof Boolean
                            && args.get(4) instanceof Boolean;
                // Current build split login focus, operation info and preview into 7, 8 and 12.
                case 7, 8, 10, 11 -> args.size() == 1;
                case 12 ->
                    args.size() == 5
                            && args.getFirst() instanceof String
                            && args.get(1) instanceof EnumValue band
                            && band.type().equals(org.tortodrone.core.WireTypes.DIFFICULTY)
                            && args.get(2) instanceof Boolean
                            && args.get(3) instanceof Boolean;
                case 3, 4 -> args.size() == 2 && args.getFirst() instanceof String;
                default -> false;
            };
            if (!valid) throw new SessionDecoder.Rejected("Invalid mission arguments");
            if (method == 3) {
                try {
                    var missionId = (String) args.getFirst();
                    var missions = session.sceneRegistry().missions();
                    var mission = missions.mission(missionId);
                    if (mission == null) throw new IOException("Unknown mission");
                    if (!mission.requirement().type().equals("conversation")
                            && !mission.requirement().type().equals("gate_conversation"))
                        throw new IOException("Start this mission from its mission gate");
                    var opening = OpeningMission.byId(missionId);
                    if (opening == OpeningMission.SECURING_CAMP) {
                        startSecuringCamp(listener.requestId());
                        return true;
                    }
                    if (opening == OpeningMission.FIRST_CONTACT) {
                        startFirstContact(listener.requestId());
                        return true;
                    }
                    if (opening != null && opening.gate())
                        throw new IOException("Start this mission from its mission gate");
                    if (session.comlink(missionId) == null)
                        throw new IOException("This mission conversation is not available yet");
                    if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
                    if (!session.sceneEntered() || !session.sceneSubscribed() || session.membership() == null)
                        throw new IOException("Enter a scene first");
                    session.reloadProfile();
                    session.loadOpeningCompletions();
                    if (!session.openingEligible(missionId)) throw new IOException(unavailableReason(missionId));
                    var own = session.selfActor();
                    if (own == null
                            || session.currentScene().simulation().snapshot().portal(own.id()) != null
                            || session.membership().health().current() <= 0)
                        throw new IOException("Cannot open this conversation right now");
                    session.conversations().openComlink(missionId);
                    session.clearArrivalComlink();
                    responder.confirmed(listener.requestId());
                } catch (IOException failure) {
                    responder.failure(listener.requestId(), failure.getMessage());
                }
                return true;
            }
            if (method == 7) {
                responder.result(
                        listener.requestId(),
                        new FireCatalog.ListValue(
                                "com.threerings.projectx.mission.data.LoginFocusRow",
                                List.of(loginFocusRow(session.loginFocusIcon()))),
                        session.currentProfile());
                return true;
            }
            if (method == 8) {
                responder.result(
                        listener.requestId(),
                        new org.tortodrone.core.world.FireCatalog.ListValue(
                                "com.threerings.projectx.operation.data.OperationInfo", java.util.List.of()),
                        session.currentProfile());
                return true;
            }
            if (method == 10 || method == 11) {
                responder.confirmed(listener.requestId());
                return true;
            }
            if (method == 1) {
                try {
                    if (session.isClosed() || !session.selected()) throw new IOException("m.internal_error");
                    var missionId = (String) args.getFirst();
                    var itemIds = (long[]) args.get(1);
                    if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
                    settleMissionExchange(missionId, itemIds);
                    responder.confirmed(listener.requestId());
                } catch (IOException failure) {
                    responder.failure(listener.requestId(), failure.getMessage());
                }
                return true;
            }
            if (method == 2 || method == 12) {
                try {
                    String missionId = (String) args.getFirst();
                    int band = ((EnumValue) args.get(1)).ordinal();
                    // Method 12 is the board's "join a party" request: the third argument is
                    // false and the fourth is the caller's auto-create preference. Method 2
                    // starts a run with (private-instance, friends-only, guild-only): the board
                    // sends (true, false, false) for solo, (true, true, true) for private and
                    // (false, false, false) when the auto-create prompt was accepted.
                    boolean privateInstance = Boolean.TRUE.equals(args.get(2));
                    boolean friends = Boolean.TRUE.equals(args.get(3));
                    boolean guild = method == 2 && Boolean.TRUE.equals(args.get(4));
                    MissionRun.Mode mode = null;
                    if (method == 2) {
                        mode = privateInstance && !friends && !guild
                                ? MissionRun.Mode.SOLO
                                : privateInstance && friends && guild
                                        ? MissionRun.Mode.PRIVATE
                                        : !privateInstance && !friends && !guild ? MissionRun.Mode.CREATE : null;
                    }
                    if (band < 0 || band > 2 || method == 2 && mode == null) throw new IOException("m.internal_error");
                    String difficulty = List.of("EASY", "MEDIUM", "HARD").get(band);
                    if (method == 12) {
                        // The board's "Join Party": the stock client sends this only when the
                        // player chose to join an existing party, and reads false as "nothing to
                        // join" to offer its own auto-create prompt. A match here joins one open
                        // public lobby instead, exactly like accepting its invitation.
                        try {
                            var member = session.partyMember();
                            if (member == null) throw new IOException("m.internal_error");
                            if (!session.matchmakingReady()) {
                                responder.result(listener.requestId(), Boolean.FALSE, session.currentProfile());
                                return true;
                            }
                            int worldId = session.currentProfile().worldId();
                            var lobby = session.sceneRegistry().joinOpenLobby(missionId, difficulty, worldId, member);
                            if (lobby == null) {
                                responder.result(listener.requestId(), Boolean.FALSE, session.currentProfile());
                                return true;
                            }
                            try {
                                // Announce the joined party as part of this travel, exactly like
                                // following an invitation, so a queued refresh cannot force the
                                // knight back to town while the lobby portal is pending.
                                session.refreshPartyForTravel();
                                if (!session.enterPartyMission(new org.tortodrone.core.party.PartyView.MissionStart(
                                        lobby.run().partyOid(),
                                        lobby.oid(),
                                        lobby.run().entrance()))) throw new IOException("m.internal_error");
                            } catch (IOException | RuntimeException failed) {
                                session.sceneRegistry().parties().abandon(member);
                                session.sceneRegistry().release(lobby, worldId);
                                throw failed;
                            }
                            responder.result(listener.requestId(), Boolean.TRUE, session.currentProfile());
                        } catch (IOException failure) {
                            responder.failure(listener.requestId(), failure.getMessage());
                        }
                        return true;
                    }
                    if (sameGateStart(missionId, difficulty, listener.requestId())) {
                        session.reloadProfile();
                        responder.confirmed(listener.requestId());
                        return true;
                    }
                    var opening = OpeningMission.byId(missionId);
                    MissionRun run;
                    ScenePortals.Entrance start;
                    if (opening != null && session.sceneRegistry().openingGate(opening) != null) {
                        var gate = preflightOpeningGate(opening);
                        run = MissionRun.opening(
                                gate, session.currentProfile().worldId(), session.partyOid(), difficulty);
                        start = gate.entrance();
                    } else {
                        run = preflightMissionRoute(missionId, difficulty, mode);
                        start = run.entrance();
                    }
                    beginMissionRun(run, start, listener.requestId());
                } catch (IOException failure) {
                    responder.failure(listener.requestId(), failure.getMessage());
                }
                return true;
            }
            // A served object/service must fail unsupported cards through the native listener.
            // Gate start is enabled only when its actual floor gameplay/route is implemented.
            responder.failure(listener.requestId(), "m.internal_error");
            return true;
        }
    }

    /**
     * One "For You Today:" row for the Uplink panel. The client localizes {@code text} from its
     * projectx bundle and dispatches {@code kind} itself: GO_TO_TOWN calls the Knight service's
     * method 11, the same return-to-town the /haven command sends, so no mission state is
     * involved. Fields are declared in {@code LoginFocusRow}'s own order because the stock
     * {@code SimpleStreamableObject} writes them as declared.
     */
    private static FireCatalog.DataValue loginFocusRow(String icon) {
        var none = FireCatalog.NullValue.INSTANCE;
        var kind = "com.threerings.projectx.mission.data.LoginFocusRow$Kind";
        return new FireCatalog.DataValue(
                "com.threerings.projectx.mission.data.LoginFocusRow",
                List.of(
                        // The stock GO_TO_TOWN row's own key ("Make your way to Haven!").
                        new FireCatalog.FieldValue("text", "java.lang.String", "m.login_welcome"),
                        // The stock guide carries ui/minimap/newconversation.png; empty hides the slot.
                        new FireCatalog.FieldValue("icon", "java.lang.String", icon.isEmpty() ? none : icon),
                        new FireCatalog.FieldValue(
                                "iconColors", "com.threerings.opengl.renderer.config.ColorizationConfig[]", none),
                        new FireCatalog.FieldValue("kind", kind, new FireCatalog.EnumValue(kind, "GO_TO_TOWN", 2)),
                        new FireCatalog.FieldValue("argument", "java.lang.String", none),
                        new FireCatalog.FieldValue("join", "com.threerings.util.Name", none)));
    }

    /**
     * A solo start runs in one private instance for one knight, so a party start has to be
     * refused up front with something the player can act on instead of the registry's internal
     * gate error. Private/create starts admit the current party instead.
     */
    private void requireSoloParty() throws IOException {
        var member = session.partyMember();
        if (member == null) throw new IOException("m.internal_error");
        var view = session.sceneRegistry().parties().view(member);
        if (view.automatic()) throw new IOException("Training groups cannot start missions");
        if (view.members().size() > 1) throw new IOException("Missions need a solo party; leave your party first");
    }

    /** Every member must be present, healthy and in town before the shared instance is created. */
    private void requirePartyReady(MissionRun.Mode mode) throws IOException {
        var member = session.partyMember();
        if (member == null) throw new IOException("m.internal_error");
        session.sceneRegistry().parties().missionMembers(member, session.partyOid(), mode);
    }

    /** The two scene-bound opening cards: Rescue Camp's Rhendon briefing and the Camp 218
     *  First Contact comlink. Both travel to their Camp scene instead of opening elsewhere. */
    private void startSecuringCamp(short requestId) throws IOException {
        requireOpeningCardTravel(OpeningMission.SECURING_CAMP);
        if (session.currentScene().map().id() == 217) {
            responder.confirmed(requestId);
            return;
        }
        beginOpeningTravel(217, null, requestId);
    }

    private void startFirstContact(short requestId) throws IOException {
        requireOpeningCardTravel(OpeningMission.FIRST_CONTACT);
        if (session.currentScene().map().id() == 218) {
            session.conversations().openComlink(OpeningMission.FIRST_CONTACT.id());
            session.clearArrivalComlink();
            responder.confirmed(requestId);
            return;
        }
        beginOpeningTravel(218, OpeningMission.FIRST_CONTACT, requestId);
    }

    private void requireOpeningCardTravel(OpeningMission opening) throws IOException {
        if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
        if (session.inReadyRoom()) throw new IOException("Return to game before entering a scene");
        if (session.forcedReceiverValue() == null || session.sceneTravelPending() || session.deferredMovePending())
            throw new IOException("Finish the current journey first");
        if (!session.sceneEntered()
                || !session.sceneSubscribed()
                || session.membership() == null
                || session.membership().health().current() <= 0) throw new IOException("Enter a scene first");
        if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
        session.reloadProfile();
        session.loadOpeningCompletions();
        if (!session.sceneRegistry()
                .missions()
                .eligible(opening.id(), session.currentProfile().progress(), session.completedOpeningKeys()))
            throw new IOException(unavailableReason(opening.id()));
    }

    /** Install the forced destination before the native notification so the client's immediate
     *  ZoneMove is accepted, then publish the notification before the confirmation response. */
    private void beginOpeningTravel(int sceneId, OpeningMission arrivalComlink, short requestId) throws IOException {
        var map = session.sceneRegistry().catalog().scene(sceneId);
        var next = session.destination(sceneId);
        var entrance = new ScenePortals.Entrance(1, map.spawnX(), map.spawnY(), map.spawnRotation());
        if (!next.simulation().placement(entrance.x(), entrance.y())) throw new IOException("Destination is blocked");
        session.closeConversation();
        session.closeTownDialog();
        if (arrivalComlink != null) session.requestArrivalComlink(arrivalComlink);
        session.beginForcedTravel(next, entrance);
        short receiver = session.forcedReceiverValue();
        responder.send(() -> responder.codec().forceDestination(responder.oid(), receiver, map.zone(), map.id()));
        responder.confirmed(requestId);
    }

    /** Why a mission card cannot start for the current knight, in text the stock chat can show. */
    private String unavailableReason(String missionId) {
        var missions = session.sceneRegistry().missions();
        var entry = missions.mission(missionId);
        if (entry == null || !MissionCatalog.drawnByClient(entry)) return "This mission is not available yet";
        var progress = session.currentProfile().progress();
        var completed = session.completedOpeningKeys();
        if (completed.contains(missionId)) return "This mission is already complete";
        if (entry.rank() > progress.rank() || entry.rank() == progress.rank() && entry.subrank() > progress.subrank())
            return "Reach the required rank first";
        if (!entry.needMission().isEmpty() && !completed.contains(entry.needMission()))
            return "Complete the previous mission first";
        var opening = OpeningMission.byId(missionId);
        if (opening != null) {
            var prerequisite = opening.prerequisite();
            if (prerequisite != null && !completed.contains(prerequisite.id()))
                return "Complete the previous mission first";
            if (progress.openingStage() >= 0 && progress.openingStage() < opening.stage())
                return "Continue the opening adventure first";
        }
        return "This mission is not available yet";
    }

    /** Re-check readiness, reload the roster snapshot and reserve the mission party gate. */
    private MissionRun preflightMissionRoute(String missionId, String difficulty, MissionRun.Mode mode)
            throws IOException {
        if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
        if (session.forcedReceiverValue() == null
                || session.sceneTravelPending()
                || session.deferredMovePending()
                || session.currentScene().map().kind().equals("level")
                || !session.inReadyRoom()
                        && (!session.sceneEntered()
                                || !session.sceneSubscribed()
                                || session.membership() == null
                                || session.membership().health().current() <= 0))
            throw new IOException("Enter a town before starting a mission");
        if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
        if (mode == MissionRun.Mode.SOLO) requireSoloParty();
        else requirePartyReady(mode);
        session.reloadProfile();
        session.loadOpeningCompletions();
        var progress = session.currentProfile().progress();
        var missions = session.sceneRegistry().missions();
        var entry = missions.mission(missionId);
        if (entry == null || !MissionCatalog.drawnByClient(entry))
            throw new IOException("This mission is not available yet");
        var route = session.sceneRegistry()
                .missionRoute(missionId, session.currentProfile().worldId(), session.partyOid(), difficulty, mode);
        if (route == null) {
            if (entry.requirement().type().equals("gate_conversation") && session.comlink(missionId) == null)
                throw new IOException("This gate conversation is not available yet");
            throw new IOException("This mission route is not available yet");
        }
        if (!missions.eligible(missionId, progress, session.completedOpeningKeys()))
            throw new IOException(unavailableReason(missionId));
        session.sceneRegistry()
                .parties()
                .missionGate(session.partyMember(), session.partyOid(), mode, () -> Boolean.TRUE);
        return route;
    }

    private OpeningGate preflightOpeningGate(OpeningMission mission) throws IOException {
        if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
        if (session.sceneTravelPending() || session.deferredMovePending())
            throw new IOException("Finish the current journey first");
        if (session.currentScene().map().id() != 217
                || !session.currentScene().map().town())
            throw new IOException("Start the Ancient Generator from the Rescue Camp");
        if (session.forcedReceiverValue() == null
                || !session.inReadyRoom()
                        && (!session.sceneEntered()
                                || !session.sceneSubscribed()
                                || session.membership() == null
                                || session.membership().health().current() <= 0))
            throw new IOException("Enter the Rescue Camp before starting the Ancient Generator");
        if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
        requireSoloParty();
        session.reloadProfile();
        session.loadOpeningCompletions();
        var progress = session.currentProfile().progress();
        var gate = session.sceneRegistry().openingGate(mission);
        if (gate == null) throw new IOException("The Ancient Generator is not available yet");
        if (!session.sceneRegistry().missions().eligible(mission.id(), progress, session.completedOpeningKeys()))
            throw new IOException(unavailableReason(mission.id()));
        session.sceneRegistry().parties().soloGate(session.partyMember(), session.partyOid(), () -> Boolean.TRUE);
        return gate;
    }

    /** A retried start for the same listener and live run is answered without a second lease. */
    private boolean sameGateStart(String missionId, String difficulty, short requestId) {
        var pending = session.pendingPortalDestination();
        var active = pending != null && pending.run() != null ? pending : session.currentScene();
        return !session.isClosed()
                && lastGateStartRequest != null
                && requestId == lastGateStartRequest
                && active.run() == lastGateStart
                && lastGateStart.missionId().equals(missionId)
                && lastGateStart.difficulty().equals(difficulty)
                && session.sceneRegistry()
                        .authorized(active, session.currentProfile().worldId(), session.partyMember());
    }

    /** Commit, acknowledge and force the move in that native order. */
    private void beginMissionRun(MissionRun run, ScenePortals.Entrance start, short requestId) throws IOException {
        var next =
                session.sceneRegistry().startRun(run, session.currentProfile().worldId(), session.partyMember());
        lastGateStart = run;
        lastGateStartRequest = requestId;
        try {
            beginForcedMissionTravel(next, start, requestId);
            if (!run.solo())
                session.sceneRegistry()
                        .parties()
                        .beginMission(session.partyMember(), run.partyOid(), next.oid(), start);
        } catch (IOException | RuntimeException failure) {
            session.sceneRegistry().release(next, session.currentProfile().worldId());
            throw failure;
        }
    }

    /** Publish the acknowledged move after the run is committed and the old scene is retired. */
    private void beginForcedMissionTravel(SceneRegistry.Instance next, ScenePortals.Entrance start, short requestId)
            throws IOException {
        synchronized (session) {
            session.closeConversation();
            session.closeTownDialog();
            var runtime = session.runtime();
            runtime.beginPortal(next, start);
            session.publishPartyState();
            runtime.retireScene(runtime.scene().oid());
            short receiver = session.forcedReceiverValue();
            responder.confirmed(requestId);
            responder.send(() -> responder.codec().forceScene(responder.oid(), receiver, next));
        }
    }

    private void settleMissionExchange(String missionId, long[] itemIds) throws IOException {
        session.reloadProfile();
        var before = session.currentProfile();
        boolean firstEver = session.completedOpeningEmpty();
        var store = session.charactersStore();
        var settled = store.services()
                .openingMissions(
                        session.sceneRegistry().town(), session.sceneRegistry().missions())
                .exchange(
                        store.accountId(),
                        session.selectedKnight().id(),
                        session.authRevision(),
                        before,
                        missionId,
                        itemIds);
        session.applyProfile(settled.profile());
        session.recordOpeningCompletion(missionId, settled.completion());
        if (settled.first()) {
            session.membership().equipment(session.visibleProfileNow());
            long dialog = session.noteMissionDialog();
            var settledProfile = session.currentProfile();
            responder.send(() -> responder
                    .codec()
                    .missionSettlement(
                            responder.oid(),
                            before,
                            settledProfile,
                            settled.completion(),
                            session.sceneRegistry().missions().grants(missionId),
                            session.sceneRegistry().missions().prestige(missionId),
                            settled.replaced(),
                            true,
                            true,
                            dialog));
            responder.send(() ->
                    responder.codec().itemChanges(responder.oid(), session.selectedKnight(), before, settledProfile));
            if (firstEver)
                responder.send(() -> responder.codec().controllerAction(responder.oid(), "new_mission", null));
            session.publishPartyState();
        }
    }
}
