package org.tortodrone.world;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.tortodrone.core.character.OccupantBadge;
import org.tortodrone.core.party.PartyView;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.EquipmentCatalog;
import org.tortodrone.core.world.FloorAdvanceRequest;
import org.tortodrone.core.world.PlayerEmotes;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneConversation;
import org.tortodrone.core.world.SceneDamage;
import org.tortodrone.core.world.SceneElevator;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.core.world.SceneKnightState;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.core.world.SceneStatus;
import org.tortodrone.core.world.WeaponCatalog;

/** One connection's membership in a scene: per-knight movement, combat, health, inventory,
 *  story, floor and lift state. The simulation owns the shared entity model and systems; every
 *  public operation revalidates membership and runs under the simulation monitor. */
public final class SceneMembership implements AutoCloseable {
    private static final int DROP_FLIGHT_MILLIS = 400;
    /** Actor tag on authored respawn pads that replace the PvP in-place auto-respawn. */
    static final String PVP_SPAWN_TAG = "pvp-spawn";

    final SceneSimulation scene;
    ActorState appearance;
    final TownMovement movement;
    final Consumer<SceneSnapshot> initialPublish;
    Consumer<SceneSnapshot> publish;
    boolean entered, detached, arrived;
    int interactionTarget;
    /** Native placeable entry key of a prop interaction prompt; null for an actor prompt. */
    String interactionEntryKey;

    int lift, dropAt;
    /** The native mineral carried in slot 5; independent from the lift slot. */
    org.tortodrone.core.world.MineralCarry mineral;

    final SceneHealth health;
    float floorHeat;
    boolean revivePending;
    /** Effective stock player flags from the owning session; never stored in the scene. */
    int playerFlags;
    /** Badge published in the occupant list, derived from the session's flags and tokens. */
    OccupantBadge badge = OccupantBadge.NORMAL;

    final PetCompanion pet;
    final MemberLoadout loadout = new MemberLoadout(this);

    public List<Long> takeUsedItems() {
        return loadout.takeUsedItems();
    }

    public boolean useItem(long id, SceneContent.Spec spec) {
        return loadout.useItem(id, spec);
    }
    /** Outcome of a persistent owned-item use; a native full-health heart is accepted
     *  without a payment and is therefore not consumed. */
    public record ItemUse<T>(boolean consumed, T payment) {}
    /** Validate, charge and apply one persistent bag item while the scene lock is held.
     *  Payment is committed only after the effect can be applied, and an item entity is
     *  reclaimed when the transaction is refused. */
    public <T> ItemUse<T> useOwnedItem(long id, SceneContent.Spec spec, SceneSimulation.RevivePayment<T> payment)
            throws java.io.IOException {
        return loadout.useOwnedItem(id, spec, payment);
    }
    /** Server-only notification after a committed item/economy operation. */
    public void effect(org.tortodrone.core.character.StarterCatalog.Model effect) {
        loadout.effect(effect);
    }

    public SceneHealth.State health() {
        synchronized (scene) {
            check();
            return health.state();
        }
    }

    /** The mineral carried in slot 5, or null; read by the publisher outside the scene tick. */
    public org.tortodrone.core.world.MineralCarry mineral() {
        synchronized (scene) {
            return mineral;
        }
    }

    public void mineral(org.tortodrone.core.world.MineralCarry value) {
        synchronized (scene) {
            if (!detached) mineral = value;
        }
    }

    public boolean arsenalZone() {
        synchronized (scene) {
            check();
            return entered
                    && portalOpen()
                    && scene.arsenalZones.stream()
                            .anyMatch(e -> e.spec()
                                    .contains(
                                            e.x(),
                                            e.y(),
                                            e.rotation(),
                                            movement.x(),
                                            movement.y(),
                                            ScenePortals.PAWN_RADIUS));
        }
    }

    public boolean equipmentAllowed() {
        synchronized (scene) {
            check();
            return entered
                    && portalOpen()
                    && health.alive()
                    && (!scene.instance.map().kind().equals("level") || arsenalZone());
        }
    }

    public void inventory(org.tortodrone.core.character.WorldProfile profile) {
        loadout.inventory(profile);
    }

    boolean canPickup(SceneContent.Spec spec) {
        return loadout.canPickup(spec);
    }

    public SceneStatus.State status() {
        synchronized (scene) {
            check();
            return health.status();
        }
    }

    public boolean heal(int amount) {
        synchronized (scene) {
            check();
            return heal(amount, SceneClock.now());
        }
    }

    boolean heal(int amount, int stamp) {
        if (!health.heal(amount)) return false;
        var capsule = scene.instance.map().content().items().get("Pickup/Capsule/Health Capsule");
        if (capsule != null) scene.weapons.effect(capsule.model("use-effect"), actor(), stamp);
        return true;
    }

    public int takeInteraction() {
        synchronized (scene) {
            check();
            int target = interactionTarget;
            interactionTarget = 0;
            return target;
        }
    }
    /** The native prop entry the last prompt addressed, consumed with {@link #takeInteraction}. */
    public String takeInteractionEntry() {
        synchronized (scene) {
            check();
            String key = interactionEntryKey;
            interactionEntryKey = null;
            return key;
        }
    }

    public List<SceneEntities.Pickup> takePickups() {
        synchronized (scene) {
            check();
            return scene.entities.takePickups(appearance.id());
        }
    }

    public float floorHeat() {
        synchronized (scene) {
            check();
            return floorHeat;
        }
    }
    /** Consume a scene-owned claim and credit the floor atomically, before publication. */
    public boolean collectHeat(int entity) {
        synchronized (scene) {
            check();
            if (!entered || !portalOpen() || !health.alive()) return false;
            int amount = scene.entities.heatClaim(appearance.id(), entity);
            if (amount <= 0) return false;
            var recipients = scene.members.values().stream()
                    .filter(m -> m.entered && !m.detached)
                    .toList();
            if (recipients.stream().anyMatch(m -> m.floorHeat > 1_000_000 - amount)) return false;
            if (!scene.entities.activateHeat(appearance.id(), entity)) return false;
            for (var member : recipients) member.floorHeat += amount;
            return true;
        }
    }

    public String pickupReceipt(int entity) {
        return scene.pickupEpoch + ":" + entity;
    }

    public void completePickup(int entity, boolean success) {
        synchronized (scene) {
            scene.entities.completePickup(appearance.id(), entity, success);
        }
    }

    volatile Runnable sceneFailure;
    /** Owner callback invoked after a tick failure, outside the simulation lock. */
    public void onSceneFailure(Runnable callback) {
        sceneFailure = callback;
    }

    SceneMembership(SceneSimulation scene, ActorState actor, Consumer<SceneSnapshot> publish) {
        this.scene = scene;
        health = new SceneHealth(scene.instance.map().content());
        health.tutorialRespawn(scene.instance.tutorial() != null);
        pet = new PetCompanion(this, scene);
        appearance = actor;
        this.initialPublish = this.publish = publish;
        health.spriteShield((damage, stamp, multiplier) -> {
            var shield = loadout.auraOwner == 0 ? this : scene.members.get(loadout.auraOwner);
            if (shield == null
                    || !shield.entered
                    || !shield.health.alive()
                    || shield.loadout.sprite == null
                    || shield.pet.shield <= 0) return SceneHealth.SpriteBlock.NONE;
            int amount = (int) Math.ceil(SceneDamage.amount(
                    SceneDamage.select(damage, false),
                    scene.instance.map().content(),
                    shield.pet.shieldDefense,
                    multiplier));
            int remaining = shield.pet.shield;
            shield.pet.shield = Math.max(0, remaining - amount);
            return new SceneHealth.SpriteBlock(
                    amount == 0 ? 0 : Math.max(0, (amount - remaining) / (float) amount), remaining > amount);
        });
        movement = new TownMovement(
                scene.instance.map().collision(),
                actor.x(),
                actor.y(),
                actor.rotation(),
                scene.instance.map().portals());
        movement.resetInput(actor.created());
        movement.beginLoading(actor.created());
        movement.dynamicPenetration((x, y) -> scene.entities.penetration(x, y, actor.id()));
        int collisionMask = Math.round(scene.instance
                .map()
                .content()
                .stats()
                .getOrDefault("player.collision-mask", SceneContent.DEFAULT_PLAYER_COLLISION_MASK));
        movement.staticCollision(scene.instance.map().staticCollision(), collisionMask);
        if (scene.instance.map().exactCollision() != null)
            movement.exactCollision(
                    scene.instance.map().exactCollision(), collisionMask, (x, y) -> scene.entities.elevatorFloor(x, y));
        movement.interaction(stamp -> {
            var prompt =
                    scene.entities.interaction(movement.x(), movement.y(), movement.rotation(), appearance.id(), lift);
            if (prompt == null) return false;
            if (prompt.action().equals("Lift")) {
                if (lift != 0) return false;
                boolean mineralLift = scene.entities.liftableMineral(prompt.actorId());
                if (!movement.lift(stamp, !mineralLift)) return false;
                var taken = mineralLift ? scene.entities.takeMineral(prompt.actorId(), actor(), stamp) : null;
                if (taken != null) {
                    // Native EquipMetaMineral: a second lift tosses the mineral already carried.
                    if (mineral != null) scene.entities.dropMineral(mineral, actor(), stamp);
                    mineral = taken;
                    return true;
                }
                if (!scene.entities.carry(prompt.actorId(), actor(), stamp)) {
                    movement.resetInput(stamp);
                    return false;
                }
                lift = prompt.actorId();
                return true;
            }
            movement.interactionDuration(scene.entities.interactionDuration(prompt));
            interactionTarget = prompt.actorId();
            // Only a prop prompt addresses the native entry itself; an interactive entity keeps its actor.
            if (prompt.actorId() > 0) {
                interactionEntryKey = null;
                scene.entities.openArsenal(prompt.actorId(), stamp);
            } else interactionEntryKey = prompt.entryKey();
            return true;
        });
        movement.throwing(stamp -> {
            if (lift == 0) return false;
            boolean snap = scene.entities.prepareDrop(lift, actor());
            boolean drop = !scene.entities.canThrow(lift) || snap;
            movement.thrown(drop, stamp);
            if (drop) dropAt = stamp + DROP_FLIGHT_MILLIS;
            else {
                scene.entities.throwLift(lift, actor(), stamp);
                lift = 0;
            }
            return true;
        });
    }

    public void enter() {
        enter(initialPublish);
    }

    public void enter(Consumer<SceneSnapshot> publication) {
        synchronized (scene) {
            check();
            publish = Objects.requireNonNull(publication);
            if (!arrived) {
                arrived = true;
                if (!scene.instance.map().town()) health.protectEntry(SceneClock.now());
            }
            entered = true;
            if (!scene.instance.map().town()) scene.recordVisited(movement.x(), movement.y());
            scene.start();
        }
    }

    public void pause() {
        synchronized (scene) {
            if (detached) return;
            releaseElevator(SceneClock.now());
            elevatorEntry = "";
            elevatorMembers = Set.of();
            entered = false;
            pendingConversation = null;
            pendingJump = null;
            pendingCompletion = null;
            pendingMemories.clear();
            pendingObjectives.clear();
            activeFloorAdvance = pendingFloorAdvance = null;
            scene.weapons.cancel(appearance.id());
            pet.cancel();
            scene.entities.releaseLifts(appearance.id(), SceneClock.now());
            lift = dropAt = 0;
            loadout.cancelPending();
            pendingAnimated = null;
            movement.resetInput(SceneClock.now());
            scene.stopIfIdle();
        }
    }

    public void resetInput() {
        synchronized (scene) {
            check();
            pendingAnimated = null;
            scene.weapons.cancelAttacks(appearance.id());
            movement.resetInput(SceneClock.now());
        }
    }

    public boolean teleport(float x, float y, float rotation) {
        synchronized (scene) {
            check();
            if (!entered || !portalOpen() || lift != 0 || loadout.busy() || !health.alive()) return false;
            if (!movement.teleport(x, y, rotation, SceneClock.now())) return false;
            interactionTarget = 0;
            interactionEntryKey = null;
            scene.weapons.cancelAttacks(appearance.id());
            return true;
        }
    }

    public boolean input(int stamp, float facing, float heading, int flags, int sceneTime, long now) {
        return input(stamp, facing, heading, flags, stamp, sceneTime, now);
    }

    public boolean input(
            int stamp, float facing, float heading, int flags, int actionChanged, int sceneTime, long now) {
        synchronized (scene) {
            check();
            boolean loading = movement.activity() == TownMovement.LOADING;
            movement.disabledCollision(scene.entities.disabledCollisionSources());
            scene.weapons.disabledSources(scene.entities.disabledCollisionSources());
            boolean accepted = entered
                    && portalOpen()
                    && movement.accept(stamp, facing, heading, flags, actionChanged, sceneTime, now);
            // Native DungeoneerLogic.finishedLoading arms INITIAL_INVULNERABILITY when the
            // client's first input ends the loading pose; scene.town knights receive none.
            if (accepted && loading && !scene.instance.map().town()) health.protectLoading(SceneClock.now());
            return accepted;
        }
    }

    public void equipment(org.tortodrone.core.character.WorldProfile profile) {
        synchronized (scene) {
            check();
            loadout.equipment(profile);
        }
    }

    public void combat(WeaponCatalog catalog, org.tortodrone.core.character.WorldProfile profile) {
        loadout.combat(catalog, profile);
    }

    public void combat(
            WeaponCatalog catalog, EquipmentCatalog modifiers, org.tortodrone.core.character.WorldProfile profile) {
        synchronized (scene) {
            check();
            loadout.combat(catalog, modifiers, profile);
        }
    }

    public boolean sit(int sceneTime, long now) {
        synchronized (scene) {
            check();
            return entered && portalOpen() && movement.sit(sceneTime, now);
        }
    }

    public boolean emote(PlayerEmotes.Descriptor emote, int sceneTime, long now) {
        synchronized (scene) {
            check();
            return entered && portalOpen() && movement.emote(emote, sceneTime, now);
        }
    }

    public boolean canOpenBox() {
        synchronized (scene) {
            check();
            return entered && portalOpen() && health.alive() && lift == 0 && !loadout.busy() && movement.canOpenBox();
        }
    }
    /** Called only with committed rewards; no storage or network work under the scene lock. */
    public void openBox(List<org.tortodrone.core.character.StarterCatalog.Model> references) {
        synchronized (scene) {
            check();
            if (!canOpenBox()) return;
            scene.weapons.cancelAttacks(appearance.id());
            movement.openBox(references, SceneClock.now());
        }
    }
    /** Animate an already-committed persistent consumable in this scene only. */
    public void confetti(String config) {
        synchronized (scene) {
            check();
            if (!canOpenBox()) return;
            scene.weapons.cancelAttacks(appearance.id());
            movement.confetti(config, SceneClock.now());
        }
    }

    String pendingAnimated;
    /** Animate a committed consumable; the scene owns its delayed effect and interruption. */
    public boolean animatedAction(String config) {
        synchronized (scene) {
            check();
            if (!canOpenBox()) return false;
            int stamp = SceneClock.now();
            if (!movement.animatedItem(config, stamp)) return false;
            scene.weapons.cancelAttacks(appearance.id());
            pendingAnimated = config;
            return true;
        }
    }

    void updateLife(int stamp) {
        if (health.alive()) {
            if (movement.dead()) {
                movement.resurrect(stamp);
                // Authored PvP respawn pads replace the in-place auto-respawn: a dead knight
                // returns at one of the pads chosen at random. Spark revives never reach here
                // because they resurrect before this tick.
                var pad = scene.entities.randomTagged(PVP_SPAWN_TAG);
                if (pad != null) movement.teleport(pad.x, pad.y, pad.rotation, stamp);
                if (!health.takeQuietRevival()) {
                    scene.weapons.effect(
                            new org.tortodrone.core.character.StarterCatalog.Model("Player/Emergency Rez", Map.of()),
                            actor(),
                            stamp);
                    scene.entities.reviveImpulse(actor(), stamp);
                }
            }
            return;
        }
        cancelElevator(stamp);
        activeFloorAdvance = pendingFloorAdvance = null;
        if (movement.dead()) return;
        scene.weapons.cancelAttacks(appearance.id());
        scene.entities.cancelClaims(appearance.id());
        if (lift != 0) scene.entities.dropLift(lift, actor(), stamp);
        lift = dropAt = interactionTarget = 0;
        interactionEntryKey = null;
        loadout.cancelPending();
        pendingAnimated = null;
        movement.die(stamp);
        if ((health.state().reviveFlags() & 8) != 0)
            scene.weapons.effect(
                    new org.tortodrone.core.character.StarterCatalog.Model("Player/Pre Emergency Rez", Map.of()),
                    actor(),
                    stamp);
    }

    public void appearance(ActorState actor) {
        synchronized (scene) {
            check();
            if (actor.id() != appearance.id() || actor.clientOid() != appearance.clientOid())
                throw new IllegalArgumentException("Actor ownership changed");
            appearance = actor;
        }
    }

    ActorState snapshotActor() {
        return actor();
    }

    ScenePortals.Trigger portalTrigger() {
        return scene.portals.trigger(appearance.id());
    }

    boolean portalOpen() {
        return scene.portals.open(appearance.id());
    }

    SceneHealth.State healthState() {
        return health.state();
    }

    /** Apply the session's effective stock player flags (published and enforced in-scene). */
    public void playerFlags(int flags, OccupantBadge badge) {
        synchronized (scene) {
            if (detached) return;
            playerFlags = flags;
            this.badge = badge;
            movement.playerFlags(flags);
        }
    }

    boolean invisible() {
        return (playerFlags & org.tortodrone.core.character.ClientFlags.INVISIBLE) != 0;
    }

    boolean invincible() {
        return (playerFlags & org.tortodrone.core.character.ClientFlags.INVINCIBLE) != 0;
    }

    ActorState petSnapshot() {
        return pet.actor();
    }

    void advancePet(int stamp) {
        pet.advance(stamp);
    }

    ActorState actor() {
        var a = appearance;
        return new ActorState(
                a.id(),
                a.clientOid(),
                a.name(),
                a.color(),
                a.created(),
                movement.x(),
                movement.y(),
                movement.rotation(),
                movement.direction(),
                movement.flags()
                        | (!scene.instance.map().town() ? SceneSimulation.TIER_ENABLED_FLAG : 0)
                        | (!scene.instance.map().town() && health.invulnerable(SceneClock.now())
                                ? SceneHealth.INVULNERABLE_FLAG
                                : 0)
                        | (health.cloaked() ? SceneSimulation.HIDDEN_FOR_DIALOG_FLAG : 0)
                        | ((playerFlags & org.tortodrone.core.character.ClientFlags.INVISIBLE) != 0
                                ? SceneSimulation.KNIGHT_INVISIBLE_FLAG
                                : 0)
                        | ((playerFlags & org.tortodrone.core.character.ClientFlags.UNCOLLIDABLE) != 0
                                ? SceneSimulation.KNIGHT_UNCOLLIDABLE_FLAG
                                : 0)
                        | ((playerFlags & org.tortodrone.core.character.ClientFlags.FAST) != 0
                                ? SceneSimulation.KNIGHT_FAST_FLAG
                                : 0)
                        | ((playerFlags & org.tortodrone.core.character.ClientFlags.INVINCIBLE) != 0
                                ? SceneHealth.INVULNERABLE_FLAG
                                : 0),
                movement.activity(),
                movement.activityStarted(),
                a.config(),
                a.gameMaster(),
                movement.combatState(),
                null,
                null,
                !health.alive() || movement.activity() == TownMovement.RESURRECT
                        ? null
                        : scene.entities.interaction(
                                movement.x(), movement.y(), movement.rotation(), appearance.id(), lift),
                new SceneKnightState(
                        movement.activityData(),
                        lift,
                        health.status(),
                        loadout.progress,
                        loadout.sprite,
                        loadout.harness,
                        scene.instance.map().town() || loadout.sprite == null ? 0 : pet.id,
                        pet.knightSkill,
                        health.hitTime()),
                null,
                badge);
    }

    SceneSimulation.ConversationRequest pendingConversation;
    SceneSimulation.ConversationJumpRequest pendingJump;
    SceneSimulation.MissionCompletionRequest pendingCompletion;
    boolean runBriefingTaken;
    final ArrayDeque<SceneSimulation.MemoryRequest> pendingMemories = new ArrayDeque<>();
    final ArrayDeque<SceneSimulation.ObjectiveRequest> pendingObjectives = new ArrayDeque<>();

    public SceneSimulation.StoryRequests takeStory() {
        synchronized (scene) {
            check();
            var result =
                    new SceneSimulation.StoryRequests(List.copyOf(pendingMemories), List.copyOf(pendingObjectives));
            pendingMemories.clear();
            pendingObjectives.clear();
            return result;
        }
    }

    public List<SceneSimulation.MemoryRequest> takeMemories() {
        synchronized (scene) {
            check();
            var result = List.copyOf(pendingMemories);
            pendingMemories.clear();
            return result;
        }
    }

    FloorAdvanceRequest activeFloorAdvance, pendingFloorAdvance;
    String elevatorEntry = "";
    Set<Integer> elevatorMembers = Set.of();
    SceneEntities.ElevatorTrip elevatorTrip;
    boolean elevatorSettled;
    boolean elevatorPayoutSettled;
    /** Server-only exit grant after party/route preflight; no native request accepts a key. */
    public boolean authorizeElevator(String key) {
        synchronized (scene) {
            return authorizeElevator(
                    key,
                    scene.members.values().stream()
                            .filter(m -> !m.detached
                                    && m.entered
                                    && m.health.alive()
                                    && m.movement.activity() != TownMovement.RESURRECT)
                            .map(m -> m.appearance.id())
                            .collect(java.util.stream.Collectors.toSet()));
        }
    }

    public boolean authorizeElevator(String key, Set<Integer> expectedMembers) {
        synchronized (scene) {
            check();
            if (elevatorTrip != null
                    || activeFloorAdvance != null
                    || !scene.instance.map().kind().equals("level")
                    || !scene.entities.elevatorEntry(key)) return false;
            if (expectedMembers == null
                    || expectedMembers.isEmpty()
                    // The riding set is the party the client sends, so the bound is admission
                    // policy rather than the number of portraits the client can draw.
                    || expectedMembers.size() > PartyView.MAX_CAPACITY
                    || !expectedMembers.contains(appearance.id())
                    || expectedMembers.stream().anyMatch(id -> id == null || id <= 0)) return false;
            elevatorEntry = key;
            elevatorMembers = Set.copyOf(expectedMembers);
            return true;
        }
    }

    public void revokeElevator() {
        synchronized (scene) {
            check();
            cancelElevator(SceneClock.now());
            elevatorEntry = "";
            elevatorMembers = Set.of();
        }
    }

    void cancelElevator(int stamp) {
        if (elevatorTrip != null) scene.entities.cancelElevator(elevatorTrip, stamp);
    }

    /** Leave the scene: an unsettled ride is cancelled for everyone; a settled member only
     *  cancels the shared trip once every rider has settled and left. */
    private void releaseElevator(int stamp) {
        var trip = elevatorTrip;
        if (trip != null && (!elevatorSettled || trip.departed().containsAll(trip.members())))
            scene.entities.cancelElevator(trip, stamp);
        elevatorTrip = null;
        elevatorSettled = elevatorPayoutSettled = false;
    }

    public boolean dropElevator(FloorAdvanceRequest request, boolean returning) {
        synchronized (scene) {
            return ownsFloorAdvance(request)
                    && elevatorTrip != null
                    && request.source() == elevatorTrip.source()
                    && scene.entities.dropElevator(elevatorTrip, returning, SceneClock.now());
        }
    }

    public boolean elevatorReady(FloorAdvanceRequest request) {
        synchronized (scene) {
            return ownsFloorAdvance(request)
                    && elevatorTrip != null
                    && request.source() == elevatorTrip.source()
                    && scene.entities.elevatorReady(elevatorTrip, SceneClock.now());
        }
    }

    public SceneElevator elevatorConfiguration(FloorAdvanceRequest request) {
        synchronized (scene) {
            return ownsFloorAdvance(request) && elevatorTrip != null && request.source() == elevatorTrip.source()
                    ? elevatorTrip.configuration()
                    : null;
        }
    }
    /** Native payout occurs at NextFloor, before the report and drop. Preserve the
     * owned request for those later phases, while forbidding a repeated transaction. */
    public <T> T settleSoloFloor(FloorAdvanceRequest request, SceneSimulation.RevivePayment<T> commit)
            throws java.io.IOException {
        synchronized (scene) {
            if (!ownsFloorAdvance(request)
                    || elevatorTrip == null
                    || request.source() != elevatorTrip.source()
                    || elevatorPayoutSettled
                    || elevatorSettled) throw new java.io.IOException("Solo floor settlement is not current");
            T result = Objects.requireNonNull(commit).commit();
            elevatorPayoutSettled = true;
            return result;
        }
    }
    /** Pin the exact live ride through the database transaction. No publication or
     * socket work is allowed in commit. A failure leaves the request retryable. */
    public <T> T settleSoloElevator(FloorAdvanceRequest request, SceneSimulation.RevivePayment<T> commit)
            throws java.io.IOException {
        synchronized (scene) {
            if (elevatorSettled || !elevatorReady(request))
                throw new java.io.IOException("Solo elevator settlement is not ready");
            var trip = elevatorTrip;
            T result = Objects.requireNonNull(commit).commit();
            // Retire before releasing the scene lock: a competing callback cannot
            // reuse a successful settlement while the session prepares its travel.
            activeFloorAdvance = pendingFloorAdvance = null;
            elevatorSettled = true;
            elevatorEntry = "";
            elevatorMembers = Set.of();
            // The shared party ride survives this member's departure for everyone still riding.
            if (trip != null) trip.depart(appearance.id());
            return result;
        }
    }

    long floorSequence;

    public FloorAdvanceRequest takeFloorAdvance() {
        synchronized (scene) {
            check();
            var request = pendingFloorAdvance;
            pendingFloorAdvance = null;
            return request;
        }
    }
    /** Revalidate the exact request after session-thread preflight; never trust a client token. */
    public boolean ownsFloorAdvance(FloorAdvanceRequest request) {
        synchronized (scene) {
            return !detached
                    && scene.members.get(appearance.id()) == this
                    && entered
                    && health.alive()
                    && portalOpen()
                    && request != null
                    && activeFloorAdvance == request;
        }
    }

    public boolean cancelFloorAdvance(FloorAdvanceRequest request) {
        synchronized (scene) {
            if (!ownsFloorAdvance(request)) return false;
            cancelElevator(SceneClock.now());
            activeFloorAdvance = pendingFloorAdvance = null;
            return true;
        }
    }

    public SceneSimulation.ConversationRequest takeConversation() {
        synchronized (scene) {
            check();
            var request = pendingConversation;
            pendingConversation = null;
            return request;
        }
    }

    public SceneSimulation.ConversationJumpRequest takeJump() {
        synchronized (scene) {
            check();
            var request = pendingJump;
            pendingJump = null;
            return request;
        }
    }

    public SceneSimulation.MissionCompletionRequest takeCompletion() {
        synchronized (scene) {
            check();
            var request = pendingCompletion;
            pendingCompletion = null;
            return request;
        }
    }

    /** The run's arrival briefing comlink, offered once per membership after the knight enters. */
    public String takeRunBriefing() {
        synchronized (scene) {
            check();
            if (runBriefingTaken || !entered) return null;
            var run = scene.instance.run();
            if (run == null || run.briefing().isEmpty()) return null;
            runBriefingTaken = true;
            return run.briefing();
        }
    }

    /** A conversation-completed mission has no elevator ride to pin; the member's own scene
     *  presence remains current through the settlement transaction. */
    public <T> T settleConversation(SceneSimulation.RevivePayment<T> commit) throws java.io.IOException {
        synchronized (scene) {
            check();
            if (!entered || !health.alive()) throw new java.io.IOException("Conversation settlement is not current");
            return Objects.requireNonNull(commit).commit();
        }
    }

    public boolean conversationResponse(SceneConversation definition, String node, int choice, ActorState source) {
        synchronized (scene) {
            check();
            return entered
                    && scene.entities.conversationResponse(
                            definition, node, choice, source, appearance.id(), SceneClock.now());
        }
    }

    public boolean conversationValid(SceneConversation definition, String node, int choice, ActorState source) {
        synchronized (scene) {
            check();
            return entered
                    && health.alive()
                    && portalOpen()
                    && scene.entities.conversationValid(
                            definition, node, choice, source, appearance.id(), SceneClock.now());
        }
    }

    public boolean conversationStart(SceneConversation definition, ActorState source) {
        synchronized (scene) {
            check();
            return entered
                    && health.alive()
                    && portalOpen()
                    && scene.entities.conversationStart(definition, source, appearance.id(), SceneClock.now());
        }
    }

    void check() {
        if (detached) throw new IllegalStateException("Scene membership is closed");
    }

    @Override
    public void close() {
        synchronized (scene) {
            if (detached) return;
            releaseElevator(SceneClock.now());
            elevatorEntry = "";
            elevatorMembers = Set.of();
            detached = true;
            pendingConversation = null;
            pendingJump = null;
            pendingCompletion = null;
            pendingMemories.clear();
            pendingObjectives.clear();
            activeFloorAdvance = pendingFloorAdvance = null;
            scene.weapons.cancel(appearance.id());
            pet.cancel();
            scene.entities.cancelClaims(appearance.id());
            scene.entities.releaseLifts(appearance.id(), SceneClock.now());
            scene.portals.clear(appearance.id());
            scene.members.remove(appearance.id(), this);
            scene.stopIfIdle();
        }
    }
}
