package org.tortodrone.server.network;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.protocol.SessionDecoder;
import org.tortodrone.world.SceneRegistry;

/** Stock admin service for one connection: item, gear, progress and sprite tools, plus the
 *  cross-session player tools. Every call is re-authorized here, including travel readiness,
 *  peer lookup and the forced admin move; the session only lends state and transitions. */
final class AdminHandler {
    private final WorldSession session;
    private final SessionResponder responder;
    private final CharacterStore store;

    AdminHandler(WorldSession session) {
        this.session = session;
        this.responder = session.responder();
        this.store = session.charactersStore();
    }

    /** One live pawn the admin tools may inspect or move to. */
    record AdminLocation(SceneRegistry.Instance scene, int world, String name, float x, float y, float rotation) {}

    /** The caller's live pawn, re-checked under the session monitor. */
    AdminLocation location() throws IOException {
        synchronized (session) {
            if (session.isClosed()
                    || !session.responder().open()
                    || !session.selected()
                    || !session.sceneSubscribed()
                    || !session.sceneEntered()
                    || session.sceneTravelPending()) throw new IOException("That knight is changing scenes");
            try {
                store.worldProfile(session.selectedKnight().name(), session.authRevision());
            } catch (CharacterStore.Refused refused) {
                throw new IOException("That knight is no longer online", refused);
            }
            var profile = session.currentProfile();
            var actor = session.currentScene().simulation().snapshot().players().stream()
                    .filter(a -> a.id() == profile.worldId())
                    .findFirst()
                    .orElseThrow(() -> new IOException("That knight is not in a ready scene"));
            return new AdminLocation(
                    session.currentScene(),
                    profile.worldId(),
                    session.selectedKnight().name(),
                    actor.x(),
                    actor.y(),
                    actor.rotation());
        }
    }

    /** Move this session to a captured location; never acquires another session monitor. */
    void travel(AdminLocation location) throws IOException {
        synchronized (session) {
            if (session.isClosed()
                    || !session.responder().open()
                    || !session.selected()
                    || (!session.inReadyRoom() && (!session.sceneSubscribed() || !session.sceneEntered()))
                    || session.forcedReceiverValue() == null
                    || session.sceneTravelPending()
                    || session.deferredMovePending()) throw new IOException("Finish entering this scene first");
            var knight = session.selectedKnight();
            try {
                store.worldProfile(knight.name(), session.authRevision());
            } catch (CharacterStore.Refused refused) {
                throw new IOException("Knight changed; reconnect", refused);
            }
            if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
            var next = location.scene();
            if (!next.map().town()) {
                var owned = session.destination(next.map().id());
                if (owned != next) {
                    if (owned != session.currentScene())
                        session.sceneRegistry()
                                .release(owned, session.currentProfile().worldId());
                    throw new IOException("That private instance belongs to another knight or party");
                }
                if (!session.sceneRegistry()
                        .authorized(next, session.currentProfile().worldId(), session.partyMember()))
                    throw new IOException("Party membership changed");
            }
            if (!next.simulation().placement(location.x(), location.y()))
                throw new IOException("Destination is blocked");
            if (next == session.currentScene() && !session.inReadyRoom()) {
                if (!session.membership().teleport(location.x(), location.y(), location.rotation()))
                    throw new IOException("Destination is blocked or the knight is busy");
                session.closeConversation();
                session.closeTownDialog();
                return;
            }
            session.closeConversation();
            session.closeTownDialog();
            beginTravel(next, location);
        }
    }

    /** The same readiness gate for every admin action that touches the live scene. */
    private synchronized void requireReady() throws IOException {
        requireReady(false);
    }

    private synchronized void requireReady(boolean roomTravel) throws IOException {
        if (session.isClosed()
                || !responder.open()
                || !session.selected()
                || (!(roomTravel && session.inReadyRoom()) && (!session.sceneSubscribed() || !session.sceneEntered()))
                || session.forcedReceiverValue() == null
                || session.sceneTravelPending()
                || session.deferredMovePending()) throw new IOException("Finish entering this scene first");
        try {
            store.worldProfile(session.selectedKnight().name(), session.authRevision());
        } catch (CharacterStore.Refused refused) {
            throw new IOException("Knight changed; reconnect", refused);
        }
        if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
    }

    /** Resolve one online knight of the same deployment; never acquires a peer monitor. */
    private WorldSession target(String name) throws IOException {
        if (name.length() < 3 || name.length() > 16 || !name.matches("[A-Za-z]+(?:-[A-Za-z]+)*"))
            throw new IOException("Enter a valid knight name");
        return SessionDirectory.activeSessions().stream()
                .filter(w -> name.equalsIgnoreCase(w.selectedKnightName()) && session.sameWorld(w))
                .findFirst()
                .orElseThrow(() -> new IOException("That knight is not online"));
    }

    /** Install the destination before the client acknowledges its move. */
    private void beginTravel(SceneRegistry.Instance next, AdminLocation location) throws IOException {
        synchronized (session) {
            var runtime = session.runtime();
            runtime.beginPortal(next, new ScenePortals.Entrance(1, location.x(), location.y(), location.rotation()));
            runtime.retireScene(session.inReadyRoom() ? 0 : runtime.scene().oid());
            short receiver = session.forcedReceiverValue();
            responder.send(() -> responder.codec().forceScene(responder.oid(), receiver, next));
        }
    }

    /** Cross-session tools deliberately acquire only one session monitor at a time. */
    boolean people(SessionDecoder.Invocation request) throws IOException {
        // Current client IDs: 12 who, 21 kick, 24 move, 27 pgo, 28 sgo, 30 zgo, 51 summon.
        int method = request.method();
        if (!Set.of(12, 21, 24, 27, 28, 30, 51).contains(method)) return false;
        var args = request.arguments();
        session.sessionLog().debug("Admin player tool invoked; method=" + method + "; args=" + summarize(args));
        if (request.oid() != SessionCodec.INVOCATION_OID
                || request.service() != SessionCodec.ADMIN_SERVICE
                || args.size() != (method == 24 ? 3 : 2)
                || !(args.getLast() instanceof SessionDecoder.Listener listener)
                || !listener.type().equals(org.tortodrone.core.WireTypes.CONFIRM_LISTENER)
                || (method == 24
                        ? !(args.get(0) instanceof Integer) || !(args.get(1) instanceof Integer)
                        : !(args.getFirst() instanceof String)))
            throw new SessionDecoder.Rejected("Invalid player admin request");
        String name = method == 24 ? null : (String) args.getFirst();
        try {
            requireReady(method == 28 || method == 30);
            if (!session.chatRate().allow(System.nanoTime()))
                throw new IOException("Please slow down before sending another command");
            if (method == 24) {
                var own = location();
                travel(new AdminLocation(
                        own.scene(),
                        own.world(),
                        own.name(),
                        (Integer) args.get(0),
                        (Integer) args.get(1),
                        own.rotation()));
            } else if (method == 28 || method == 30) {
                org.tortodrone.core.world.MapScene map = null;
                String key = name.strip();
                for (var candidate : session.sceneRegistry().catalog().scenes()) {
                    boolean match = method == 30
                            ? candidate.town()
                                    && (candidate.zoneName().equalsIgnoreCase(key)
                                            || candidate.zoneName().equalsIgnoreCase("%town:m." + key)
                                            || candidate.zoneName().equalsIgnoreCase("%zone:m." + key)
                                            || Integer.toString(candidate.zone())
                                                    .equals(key))
                            : candidate.name().equalsIgnoreCase(key)
                                    || Integer.toString(candidate.id()).equals(key)
                                    || candidate.name().equalsIgnoreCase("%town:m." + key);
                    if (match) {
                        map = candidate;
                        break;
                    }
                }
                if (map == null) throw new IOException("No deployed scene or zone matches that name or ID");
                AdminLocation location;
                synchronized (session) {
                    requireReady(true);
                    var next = session.destination(map.id());
                    if (next == session.currentScene() && !session.inReadyRoom())
                        throw new IOException("You are already in that scene");
                    location = new AdminLocation(
                            next,
                            session.currentProfile().worldId(),
                            session.selectedKnight().name(),
                            map.spawnX(),
                            map.spawnY(),
                            map.spawnRotation());
                }
                travel(location);
            } else {
                var target = target(name);
                var location = target.adminHandler().location();
                if (method == 12) {
                    session.adminFeedback(location.name() + "; knight=" + location.world() + "; scene="
                            + location.scene().map().name() + " ("
                            + location.scene().map().id() + "); instance="
                            + location.scene().oid());
                } else if (method == 21) {
                    if (target == session) throw new IOException("You cannot kick yourself");
                    // Recheck identity/readiness immediately before ending only this live connection.
                    synchronized (target) {
                        target.adminHandler().location();
                        target.close();
                    }
                    target.responder().disconnect();
                } else if (method == 27) {
                    requireReady();
                    if (location.scene() == session.currentScene())
                        throw new IOException("That knight is already in this scene");
                    travel(location);
                } else {
                    if (target == session) throw new IOException("You are already here");
                    var own = location();
                    requireReady();
                    if (location.scene() == own.scene()) throw new IOException("That knight is already in this scene");
                    target.adminHandler().travel(own);
                }
            }
            responder.confirmed(listener.requestId());
        } catch (IOException refused) {
            adminFailure(listener, method, args, refused.getMessage());
        }
        return true;
    }

    /** Stock admin service, resolved by the client from the bootstrap; every call is authorized here. */
    void dispatch(SessionDecoder.Invocation request) throws IOException {
        synchronized (session) {
            if (request.service() != SessionCodec.ADMIN_SERVICE || request.oid() != SessionCodec.INVOCATION_OID) return;
            var args = request.arguments();
            SessionDecoder.Listener listener =
                    args.isEmpty() || !(args.getLast() instanceof SessionDecoder.Listener last) ? null : last;
            String failure = null;
            int method = request.method();
            if (method != 1
                    && method != 4
                    && method != 16
                    && method != 44
                    && method != 6
                    && method != 7
                    && method != 41
                    && method != 42
                    && method != 23
                    && method != 45
                    && method != 46
                    && method != 47
                    && method != 49
                    && method != 8
                    && method != 40
                    && method != 55) {
                // Unknown tools must not leave the stock dashboard waiting for a callback.
                String reason = session.gameMasterRole()
                        ? "Placeholder: this admin tool is not implemented yet"
                        : "Game Master permission required";
                if (listener != null) adminFailure(listener, method, args, reason);
                else {
                    session.sessionLog()
                            .info("Admin tool unavailable; method=" + method + "; reason=" + reason + "; args="
                                    + summarize(args));
                    session.unavailable(reason);
                }
                return;
            }
            if (listener == null
                    || !listener.type()
                            .equals(org.tortodrone.core.WireTypes.LISTENER_PREFIX
                                    + (method == 23 ? "ResultMarshaller" : "ConfirmMarshaller"))) {
                // No callback means no panel is waiting; never end the session over it.
                session.sessionLog()
                        .warn("Admin tool ignored; method=" + method + "; missing or foreign callback; args="
                                + summarize(args));
                return;
            }
            session.sessionLog().debug("Admin tool invoked; method=" + method + "; args=" + summarize(args));
            if (method == 1 || method == 4) {
                if (args.size() != (method == 1 ? 3 : 2)
                        || !(args.getFirst() instanceof Integer slot)
                        || method == 1 && !(args.get(1) instanceof String)) {
                    adminFailure(listener, method, args, "Invalid accessory admin request");
                    return;
                }
                try {
                    requireReady();
                    if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
                    var knight = session.selectedKnight();
                    var result = store.services()
                            .town(session.sceneRegistry().town())
                            .adminAccessory(
                                    store.accountId(),
                                    knight.id(),
                                    session.authRevision(),
                                    slot,
                                    method == 1 ? (String) args.get(1) : null,
                                    knight.costume());
                    session.townChanged(result);
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 16 || method == 44) {
                if (args.size() != (method == 16 ? 2 : 3)
                        || !(args.getFirst() instanceof Integer)
                        || method == 44 && !(args.get(1) instanceof Integer)) {
                    adminFailure(listener, method, args, "Invalid progress admin request");
                    return;
                }
                try {
                    if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
                    if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
                    if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
                    var knight = session.selectedKnight();
                    var result = store.services()
                            .town(session.sceneRegistry().town())
                            .adminProgress(store.accountId(), knight.id(), session.authRevision(), method, args);
                    session.townChanged(result);
                    if (method == 44)
                        responder.send(
                                () -> responder.codec().knightProgress(responder.oid(), session.currentProfile()));
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 8) {
                // Stock EffectFirer: ProjectXAdminMarshaller.b(ConfigReference, callback).
                if (args.size() != 2
                        || !(args.getFirst() instanceof org.tortodrone.core.wire.ConfigReference reference)) {
                    adminFailure(listener, method, args, "Invalid effect fire request");
                    return;
                }
                try {
                    requireReady();
                    if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
                    if (reference.name() == null
                            || reference.name().isBlank()
                            || reference.name().length() > 512) throw new IOException("Invalid effect fire request");
                    session.membership()
                            .effect(new org.tortodrone.core.character.StarterCatalog.Model(
                                    reference.name(), reference.arguments()));
                    session.sessionLog()
                            .info("Fired effect; knightId="
                                    + session.currentProfile().worldId() + "; effect=" + reference.name());
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 40) {
                // Stock /toggle: ProjectXAdminMarshaller.a(int flag, boolean set, callback).
                if (args.size() != 3
                        || !(args.get(0) instanceof Integer flag)
                        || !(args.get(1) instanceof Boolean set)) {
                    adminFailure(listener, method, args, "Invalid player flag request");
                    return;
                }
                try {
                    if (!session.selected()) throw new IOException("Select a knight first");
                    if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
                    if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
                    var knight = session.selectedKnight();
                    var result = store.services()
                            .town(session.sceneRegistry().town())
                            .adminFlags(store.accountId(), knight.id(), session.authRevision(), flag, set);
                    session.townChanged(result);
                    session.publishClientFlags();
                    session.sessionLog()
                            .info("Toggled player flag; knightId="
                                    + session.currentProfile().worldId() + "; flag="
                                    + org.tortodrone.core.character.ClientFlags.name(flag) + "; set=" + set
                                    + "; flags=" + result.result());
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 55) {
                // Stock /achievement: ProjectXAdminMarshaller.a(String knight, Achievement.Type, callback).
                if (args.size() != 3
                        || !(args.getFirst() instanceof String name)
                        || !(args.get(1) instanceof org.tortodrone.core.wire.EnumValue type)
                        || !type.type().equals("com.threerings.projectx.data.Achievement$Type")) {
                    adminFailure(listener, method, args, "Invalid achievement unlock request");
                    return;
                }
                try {
                    if (!session.selected()) throw new IOException("Select a knight first");
                    if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
                    var knight = session.selectedKnight();
                    if (!name.equalsIgnoreCase(knight.name()))
                        throw new IOException("Select " + name + " first; unlocking another knight's achievement "
                                + "is not implemented");
                    var result = store.services()
                            .town(session.sceneRegistry().town())
                            .adminAchievement(store.accountId(), knight.id(), session.authRevision(), type.ordinal());
                    session.townChanged(result);
                    session.sessionLog()
                            .info("Unlocked achievement; knightId="
                                    + session.currentProfile().worldId() + "; type="
                                    + org.tortodrone.core.character.NativeAchievements.name(type.ordinal())
                                    + "; alreadyUnlocked=" + Boolean.FALSE.equals(result.result()));
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 41 || method == 42 || method == 23) {
                if (args.size() != 3
                        || !(args.getFirst() instanceof Integer)
                        || !(method == 41 ? args.get(1) instanceof Float : args.get(1) instanceof Integer)) {
                    adminFailure(listener, method, args, "Invalid gear admin request");
                    return;
                }
                try {
                    if (session.isClosed() || !session.selected()) throw new IOException("Select a knight first");
                    if (!session.gameMasterRole()) throw new IOException("Game Master permission required");
                    if (session.tradeHandler().active()) throw new IOException("Finish the trade first");
                    var knight = session.selectedKnight();
                    var result = store.services()
                            .town(session.sceneRegistry().town())
                            .adminGear(store.accountId(), knight.id(), session.authRevision(), method, args);
                    session.townChanged(result);
                    if (method == 23) responder.result(listener.requestId(), result.result(), session.currentProfile());
                    else responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            if (method == 49) {
                // Stock ActorSpawner and /spawn call ProjectXAdminMarshaller.a(ConfigReference,
                // boolean ally, callback), id 49 in the installed build.
                if (args.size() != 3
                        || !(args.getFirst() instanceof org.tortodrone.core.wire.ConfigReference reference)
                        || !(args.get(1) instanceof Boolean ally)) {
                    adminFailure(listener, method, args, "Invalid monster spawn request");
                    return;
                }
                try {
                    if (ally)
                        throw new IOException(
                                "Ally spawning is not implemented; clear the ally option to spawn a hostile monster");
                    requireReady();
                    store.services()
                            .town(session.sceneRegistry().town())
                            .requireGameMaster(store.accountId(), session.authRevision());
                    var location = location();
                    if (location.scene().map().town())
                        throw new IOException("Monsters can only be spawned in a level scene");
                    // The stock spawner also streams its own variant knobs; only the two
                    // placement options this server honours are read, the rest stay panel state.
                    int count = 1;
                    float radius = 0;
                    for (var entry : reference.arguments().entrySet()) {
                        if (entry.getValue() == null) continue;
                        if (entry.getKey().equals("count")) count = adminInteger(entry.getValue(), "count");
                        else if (entry.getKey().equals("radius")) radius = adminNumber(entry.getValue(), "radius");
                    }
                    location.scene()
                            .simulation()
                            .spawnMonsters(
                                    reference.name(), location.x(), location.y(), location.rotation(), count, radius);
                    session.sessionLog()
                            .info("Spawned monster; knightId="
                                    + session.currentProfile().worldId() + "; type=" + reference.name() + "; count="
                                    + count);
                    responder.confirmed(listener.requestId());
                } catch (IOException refused) {
                    adminFailure(listener, method, args, refused.getMessage());
                }
                return;
            }
            failure = method == 6 ? createItem(args) : adminSprite(method, args);
            if (failure == null) responder.confirmed(listener.requestId());
            else adminFailure(listener, method, args, failure);
        }
    }

    /** A failed tool is operator-visible at INFO so a broken panel can be diagnosed later. */
    private void adminFailure(SessionDecoder.Listener listener, int method, List<Object> args, String reason)
            throws IOException {
        session.sessionLog()
                .info("Admin tool failed; method=" + method + "; reason=" + reason + "; args=" + summarize(args));
        responder.failure(listener.requestId(), reason);
    }

    /** Bounded argument text: names, numbers and request ids only; never dump large payloads. */
    private static String summarize(List<Object> args) {
        var text = new StringBuilder("[");
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) text.append(", ");
            Object value = args.get(i);
            if (value instanceof SessionDecoder.Listener listener)
                text.append("listener#").append(listener.requestId());
            else if (value instanceof org.tortodrone.core.wire.ConfigReference reference)
                text.append("ref(").append(trim(reference.name())).append(')');
            else if (value instanceof String string)
                text.append('"').append(trim(string)).append('"');
            else text.append(value);
        }
        return text.append(']').toString();
    }

    private static String trim(String value) {
        if (value == null) return "null";
        return value.length() <= 64 ? value : value.substring(0, 64) + "…";
    }

    private static int adminInteger(Object value, String name) throws IOException {
        if (!(value instanceof Number number)) throw new IOException(name + " must be an integer");
        double parsed = number.doubleValue();
        if (!Double.isFinite(parsed)
                || parsed != Math.rint(parsed)
                || parsed < Integer.MIN_VALUE
                || parsed > Integer.MAX_VALUE) throw new IOException(name + " must be an integer");
        return (int) parsed;
    }

    private static float adminNumber(Object value, String name) throws IOException {
        if (!(value instanceof Number number)) throw new IOException(name + " must be a number");
        float parsed = number.floatValue();
        if (!Float.isFinite(parsed)) throw new IOException(name + " must be a number");
        return parsed;
    }

    private String adminSprite(int method, List<Object> args) throws IOException {
        boolean valid = switch (method) {
            case 7 -> args.size() == 2 && args.getFirst() instanceof org.tortodrone.core.wire.ConfigReference;
            case 45 -> args.size() == 2 && args.getFirst() instanceof Integer;
            case 46 -> args.size() == 4 && args.subList(0, 3).stream().allMatch(v -> v instanceof Integer);
            case 47 -> args.size() == 3 && args.subList(0, 2).stream().allMatch(v -> v instanceof Integer);
            default -> false;
        };
        if (!valid) return "Invalid sprite admin request";
        try {
            if (session.isClosed() || !session.selected()) return "Select a knight first";
            if (!session.gameMasterRole()) return "Game Master permission required";
            var knight = session.selectedKnight();
            var result = store.services()
                    .town(session.sceneRegistry().town())
                    .adminSprite(store.accountId(), knight.id(), session.authRevision(), method, args);
            session.townChanged(result);
            session.sessionLog()
                    .info("Updated battle sprite; knightId="
                            + session.currentProfile().worldId() + "; adminMethod=" + method);
            return null;
        } catch (IOException refused) {
            return refused.getMessage();
        }
    }

    /** ProjectXAdminMarshaller.createItem(config, quantity, locked, expireDays), stock method six. */
    private String createItem(List<Object> args) throws IOException {
        if (args.size() != 5
                || !(args.get(0) instanceof org.tortodrone.core.wire.ConfigReference reference)
                || reference.name() == null
                || !(args.get(1) instanceof Integer quantity)
                || !(args.get(2) instanceof Boolean locked)
                || !(args.get(3) instanceof Integer expireDays)) return "Invalid item creation request";
        try {
            if (!session.selected()) return "Select a knight first";
            // The stored grant re-checks this account's privileges in the same transaction.
            if (!session.gameMasterRole()) return "Game Master permission required";
            if (quantity < 1 || quantity > ItemCatalog.GRANT_LIMIT)
                return "Quantity must be between 1 and " + ItemCatalog.GRANT_LIMIT;
            if (expireDays < 0 || expireDays > 3650) return "Expiry must be between 0 and 3650 days";
            var knight = session.selectedKnight();
            var entry = store.catalog().require(reference.name());
            try {
                store.worldProfile(knight.name(), session.authRevision());
            } catch (CharacterStore.Refused refused) {
                throw new IOException("Knight changed; reconnect", refused);
            }
            var before = session.visibleProfileNow();
            session.applyProfile(store.createItem(
                    knight.name(), entry.config(), quantity, session.authRevision(), locked, expireDays));
            var after = session.visibleProfileNow();
            responder.send(() -> responder.codec().itemChanges(responder.oid(), knight, before, after));
            session.sessionLog()
                    .info("Created " + quantity + " x " + entry.displayName() + "; knightId="
                            + session.currentProfile().worldId() + "; config=" + entry.config());
            return null;
        } catch (IOException refused) {
            return refused.getMessage();
        }
    }
}
