package org.tortodrone.world;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.InteractionState;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.ScenePickupState;
import org.tortodrone.core.world.ScenePortals;

/** Pickup claims, magnetism/heal contact and interaction targeting for one scene instance.
 *  Claims are settled on the scene tick; wall time never decides a claim outcome. */
final class InteractionSystem {
    private final SceneEntities scene;
    private final Set<SceneEntity> candidates = new LinkedHashSet<>();

    InteractionSystem(SceneEntities scene) {
        this.scene = scene;
    }

    private static boolean candidate(SceneEntity entity) {
        return entity.interactive || SceneEntities.liftKind(entity.kind) || entity.kind.equals("Door");
    }

    void add(SceneEntity entity) {
        if (candidate(entity)) candidates.add(entity);
    }

    void remove(SceneEntity entity) {
        candidates.remove(entity);
    }

    List<SceneEntities.Pickup> takePickups(int player) {
        var result = new ArrayList<SceneEntities.Pickup>();
        for (var e : scene.entityValues())
            if (e.claim == player && !e.claimTaken) {
                e.claimTaken = true;
                result.add(pickup(e));
            }
        return List.copyOf(result);
    }

    List<SceneEntities.Pickup> pendingPickups(int player) {
        return scene.entityValues().stream()
                .filter(e -> e.claim == player)
                .map(InteractionSystem::pickup)
                .toList();
    }

    private static SceneEntities.Pickup pickup(SceneEntity e) {
        return new SceneEntities.Pickup(
                e.id,
                e.spec.text("pickup-item", ""),
                e.spec.flag("pickup-transient", false),
                e.spec.fields().containsKey("pickup-equip-slot") ? e.spec.integer("pickup-equip-slot", 0) : null,
                e.spec.integer("pickup-heat", 0));
    }

    int heatClaim(int player, int actor) {
        var e = scene.entity(actor);
        return e != null && e.destroyed == Integer.MAX_VALUE && e.claim == player && e.claimTaken
                ? e.spec.integer("pickup-heat", 0)
                : 0;
    }

    boolean activateHeat(int player, int actor) {
        var e = scene.entity(actor);
        if (heatClaim(player, actor) <= 0) return false;
        var target = scene.occupants().stream()
                .filter(p -> p.id() == player && p.clientOid() > 0)
                .findFirst()
                .orElse(null);
        if (target == null) return false;
        e.pickupState = new ScenePickupState(target.clientOid(), scene.lastStamp());
        float speed = e.spec.number("vacuum-speed", 0);
        e.destroyed = scene.lastStamp()
                + (speed <= 0 ? 0 : (int) (Math.hypot(target.x() - e.x, target.y() - e.y) * 1000 / speed));
        e.claim = 0;
        e.claimTaken = false;
        return true;
    }

    void reconsider(int player) {
        for (var e : scene.entityValues()) e.refusedPickups.remove(player);
    }

    void complete(int player, int actor, boolean success) {
        var e = scene.entity(actor);
        if (e == null || e.claim != player) return;
        // Claims are produced by advance: settle on that scene tick, including under
        // a deterministic clock. Wall time can precede an explicitly advanced tick.
        e.claim = 0;
        e.claimTaken = false;
        boolean vacuum = e.suction;
        e.suction = false;
        if (!success) {
            e.refusedPickups.add(player);
            return;
        }
        var target = vacuum
                ? scene.occupants().stream()
                        .filter(p -> p.id() == player && p.clientOid() > 0)
                        .findFirst()
                        .orElse(null)
                : null;
        if (target == null) {
            e.destroyed = scene.lastStamp();
            return;
        }
        // The claiming client draws the native suction flight from the activation, so the
        // shared actor stays published until that flight finishes; the server never moves it.
        float speed = e.spec.number("vacuum-speed", 0);
        float distance = (float) Math.hypot(target.x() - e.x, target.y() - e.y);
        e.pickupState = new ScenePickupState(target.clientOid(), scene.lastStamp());
        e.destroyed = scene.lastStamp() + (speed <= 0 ? 0 : (int) (distance * 1000 / speed));
    }

    void cancel(int player) {
        for (var e : scene.entityValues()) {
            if (e.claim == player && !e.claimTaken) {
                e.claim = 0;
                e.suction = false;
            }
            e.refusedPickups.remove(player);
        }
    }

    int duration(int id) {
        var e = scene.entity(id);
        return e == null
                ? 670
                : e.spec.integer("interaction-duration", Set.of("Talk", "Shop").contains(action(e)) ? 1667 : 670);
    }
    /** A native prop interaction has no actor: its own prompt kind decides the native duration. */
    int duration(InteractionState prompt) {
        if (prompt.entryKey() == null) return duration(prompt.actorId());
        for (var entry : scene.interactionPoints())
            if (entry.key().equals(prompt.entryKey()))
                return entry.spec()
                        .integer("interaction-duration", Set.of("Talk", "Shop").contains(prompt.action()) ? 1667 : 670);
        return 670;
    }

    private String action(SceneEntity e) {
        String station = e.spec.text("town-kind", "");
        String fallback = SceneEntities.liftKind(e.kind)
                ? "Lift"
                : scene.content().conversations().containsKey(e.spec.text("dialogue", e.config.name()))
                        ? "Talk"
                        : Set.of("OpenShop", "OpenDepot", "OpenAuction").contains(station) ? "Shop" : "Interact";
        return e.spec.text("interaction-action", fallback);
    }

    InteractionState interaction(float x, float y, float rotation) {
        return interaction(x, y, rotation, 0, 0);
    }
    /** Carried keys can address only a compatible closed door in this scene. */
    InteractionState interaction(float x, float y, float rotation, int owner, int lift) {
        var carried = lift == 0 ? null : scene.entity(lift);
        boolean key = carried != null
                && carried.destroyed == Integer.MAX_VALUE
                && carried.carrier == owner
                && SceneEntities.liftKind(carried.kind)
                && carried.spec.text("actionable-signal", "").equals("gold_unlock");
        SceneEntity nearest = null;
        float best = Float.POSITIVE_INFINITY;
        float c = (float) Math.cos(rotation), s = (float) Math.sin(rotation);
        for (var e : candidates)
            if ((key
                            ? e.kind.equals("Door")
                                    && e.spec.text("door-lock", "").equals("gold")
                                    && (e.flags & 4) == 0
                            : e.interactive || SceneEntities.liftKind(e.kind) && (e.flags & 12) == 0)
                    && e.destroyed == Integer.MAX_VALUE) {
                float ox = e.spec.number("interaction-offset-x", .7f), oy = e.spec.number("interaction-offset-y", 0);
                float px = x + ox * c - oy * s, py = y + ox * s + oy * c;
                float distance = (float) Math.hypot(px - e.x, py - e.y);
                float radius = e.spec.number("interaction-radius", .4f) + e.spec.number("interaction-expansion", 0);
                if (e.spec.contains(e.x, e.y, e.rotation, px, py, radius) && distance < best) {
                    nearest = e;
                    best = distance;
                }
            }
        if (nearest == null) return prop(x, y, rotation, c, s);
        String description = nearest.spec.text("description", "");
        String action = key ? "UnlockGold" : action(nearest);
        return new InteractionState(
                nearest.id,
                description.isEmpty() ? null : new StarterCatalog.Model(description, Map.of()),
                action,
                nearest.entrySource() ? nearest.binding.key() : null);
    }

    /** A native prop interaction answers for its own placeable entry, never for an actor. */
    private InteractionState prop(float x, float y, float rotation, float c, float s) {
        SceneContent.Entry nearest = null;
        float best = Float.POSITIVE_INFINITY;
        for (var entry : scene.interactionPoints()) {
            var spec = entry.spec();
            float ox = spec.number("interaction-offset-x", .7f), oy = spec.number("interaction-offset-y", 0);
            float px = x + ox * c - oy * s, py = y + ox * s + oy * c;
            float radius = spec.number("interaction-radius", .4f) + spec.number("interaction-expansion", 0);
            if (!spec.contains(entry.x(), entry.y(), entry.rotation(), px, py, radius)) continue;
            float distance = (float) Math.hypot(px - entry.x(), py - entry.y());
            if (distance < best) {
                nearest = entry;
                best = distance;
            }
        }
        if (nearest == null) return null;
        String description = nearest.spec().text("description", "");
        return new InteractionState(
                0,
                description.isEmpty() ? null : new StarterCatalog.Model(description, Map.of()),
                nearest.spec().text("interaction-action", "Interact"),
                nearest.key());
    }

    void collect(SceneEntity e, float elapsed, List<ActorState> players) {
        boolean heal = e.spec.integer("pickup-heal", 0) > 0;
        if (e.spec.text("pickup-item", "").isEmpty() && e.spec.integer("pickup-heat", 0) == 0 && !heal) return;
        // A native per-member award carries its owner: only that member may claim it.
        int owner = e.spec.integer("pickup-member", 0);
        for (var player : players) {
            if (owner > 0 && player.id() != owner) continue;
            if (!scene.activePlayer(player.id()) || !scene.pickupEligible(player.id(), e.spec)) continue;
            float dx = player.x() - e.x, dy = player.y() - e.y, distance = (float) Math.hypot(dx, dy);
            float reach = e.spec.number("radius", 0) + ScenePortals.PAWN_RADIUS;
            if (distance > reach + e.spec.number("vacuum-expansion", 0)) {
                e.refusedPickups.remove(player.id());
                continue;
            }
            if (e.refusedPickups.contains(player.id())) continue;
            if (e.spec.integer("pickup-heat", 0) > 0) {
                e.claim = player.id();
                return;
            }
            if (distance <= reach) {
                // Native hearts heal on contact and stay put while the knight is full.
                if (heal) {
                    if (scene.healPlayer(player.id(), e.spec.integer("pickup-heal", 0)))
                        e.destroyed = scene.lastStamp();
                    else e.refusedPickups.add(player.id());
                } else {
                    e.claim = player.id();
                    e.suction = false;
                }
                return;
            }
            // Native PickupLogic activates a shared pickup anywhere inside its vacuum
            // expansion. The claiming client animates the flight from the activation, so
            // the server claims it in place instead of stepping its position.
            float speed = e.spec.number("vacuum-speed", 0);
            if (speed <= 0) return;
            if (heal) {
                // A heart heals only on contact, so it keeps the server-authoritative walk in;
                // shared item rewards are the pickups the claiming client draws itself.
                float step = Math.min(distance, speed * elapsed);
                float x = e.x + dx * step / distance, y = e.y + dy * step / distance;
                if (scene.terrain().walkableSegment(e.x, e.y, x, y)) {
                    e.x = x;
                    e.y = y;
                    scene.moved(e);
                }
                return;
            }
            e.claim = player.id();
            e.suction = true;
            return;
        }
    }
}
