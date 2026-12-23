package org.tortodrone.server.network;

import java.io.IOException;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.protocol.SessionDecoder;

/** Movement input for one connection's owned scene.
 *
 * <p>Client input is intent: frames are validated against the current subscription and handed
 * to the scene membership, which owns simulation state. Late frames for a scene that is
 * already departing are dropped until the destination is ready.
 */
final class SceneInputHandler {
    private static final long DROP_LOG_INTERVAL_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);

    private final WorldSession session;
    private long lastDropLogged;

    SceneInputHandler(WorldSession session) {
        this.session = session;
    }

    void input(SessionDecoder.Input input) throws IOException {
        synchronized (session) {
            // Input is advisory: a frame for a scene this connection no longer owns
            // (a portal move in flight, or a different instance) is dropped, never fatal.
            boolean ready = !session.isClosed()
                    && session.responder().open()
                    && session.sceneSubscribed()
                    && session.sceneEntered();
            if (!ready || input.oid() != session.currentScene().oid()) {
                logDrop(ready ? "unsubscribed scene" : "session not ready", input.oid());
                return;
            }
            // TCP delivers every queued snapshot in order, even while scene loading delays input.
            // Client acknowledgements are for unreliable transport; they do not choose our baseline.
            long now = WorldSession.monotonicTime();
            int sceneTime = SceneClock.now();
            if (!session.sceneRegistry()
                    .authorized(session.currentScene(), session.currentProfile().worldId(), session.partyMember()))
                return; // Revoked memberships await their queued safe return.
            session.ping((short) Math.max(0, Math.min(Short.MAX_VALUE, (long) sceneTime - input.smoothedTime())));
            for (var frame : input.frames())
                if (session.membership()
                        .input(
                                frame.timestamp(),
                                frame.rotation(),
                                frame.direction(),
                                frame.flags(),
                                frame.actionChanged(),
                                sceneTime,
                                now)) session.acknowledge(frame.timestamp());
        }
    }

    /** One line per interval keeps a stale or hostile client from flooding the session log. */
    private void logDrop(String reason, int oid) {
        long now = System.nanoTime();
        if (now - lastDropLogged < DROP_LOG_INTERVAL_NANOS) return;
        lastDropLogged = now;
        session.sessionLog().debug("Dropped movement input for scene " + oid + " (" + reason + ")");
    }
}
