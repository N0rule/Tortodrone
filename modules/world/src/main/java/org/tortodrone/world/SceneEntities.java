package org.tortodrone.world;

import java.util.*;
import org.tortodrone.core.character.KnightMemory;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.CollisionMap;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.InteractionState;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.LootCatalog;
import org.tortodrone.core.world.MonsterArchetype;
import org.tortodrone.core.world.MonsterCatalog;
import org.tortodrone.core.world.PreparedActor;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneCombatEvent;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneConversation;
import org.tortodrone.core.world.SceneEffect;
import org.tortodrone.core.world.SceneElevator;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.core.world.SceneScript;
import org.tortodrone.core.world.SceneShape;
import org.tortodrone.core.world.SceneStatus;

/** Instance-owned native actors, pad regeneration, movement and damage targets. */
public final class SceneEntities implements SceneWeapons.Targets {
    /** Identity-owned ride; never a client token or an arbitrary destination. */
    public static final class ElevatorTrip {
        private final ActorState source;
        private final List<Integer> members;
        private final SceneElevator configuration;
        private final int started;

        ElevatorTrip(ActorState source, List<Integer> members, SceneElevator configuration, int started) {
            this.source = source;
            this.members = List.copyOf(members);
            this.configuration = configuration;
            this.started = started;
        }

        public ActorState source() {
            return source;
        }

        public List<Integer> members() {
            return members;
        }

        public SceneElevator configuration() {
            return configuration;
        }

        public int started() {
            return started;
        }

        /** Members that settled this ride and left the scene; the trip stays valid for the rest. */
        private final java.util.Set<Integer> departed = new java.util.HashSet<>();

        void depart(int member) {
            departed.add(member);
        }

        java.util.Set<Integer> departed() {
            return departed;
        }
    }

    private final ElevatorSystem elevatorSystem = new ElevatorSystem(this);
    private final SceneCollisions collisions = new SceneCollisions(this);
    private final WaveSystem waveSystem = new WaveSystem(this);
    private final PotSystem pots = new PotSystem(this);
    private final InteractionSystem interactions = new InteractionSystem(this);
    private final HeartDrops hearts = new HeartDrops(this);
    private final DamageSystem damageSystem = new DamageSystem(this);
    private final SceneLogic logic = new SceneLogic(this);
    private final LiftSystem lifts = new LiftSystem(this);
    private final SceneSpawns spawns = new SceneSpawns(this);
    private final SceneTick tick = new SceneTick(this);
    /** Per-entry thorn deadlines: a native intersection hazard is gated by its own refractory. */
    private final Map<String, Map<Integer, Integer>> hazardHits = new LinkedHashMap<>();

    public void elevators(SceneCallbacks.ElevatorControl control) {
        elevatorSystem.control(control);
    }

    public record Pickup(int entityId, String item, boolean temporary, Integer equippedSlot, int heat) {
        public Pickup(int entityId, String item, boolean temporary, Integer equippedSlot) {
            this(entityId, item, temporary, equippedSlot, 0);
        }
    }

    private static final Set<String> SUPPORTED = Set.of(
            "Actor",
            "Agent",
            "Stranger",
            "Monster",
            "Generator",
            "Door",
            "Switch",
            "EntryState",
            "Block",
            "Block$Stateful",
            "Pickup",
            "Trap",
            "Bomb",
            "DungeonLift",
            "Lift",
            "TerritoryProp");

    static boolean liftKind(String kind) {
        return kind.equals("DungeonLift") || kind.equals("Lift");
    }
    /** Damage wakes a monster even when it was hit outside every activation radius. */
    static final int DAMAGE_ENGAGE_MILLIS = 5000;
    /** Reuse a clear line of sight briefly; damage or a moved target invalidates it. */
    static final int SIGHT_CACHE_MILLIS = 150;

    static final float SIGHT_CACHE_DISTANCE = .5f;
    /** Default server-side wave policy; config/server.yml can tune the per-scene bounds. */
    static final int MAX_ALIVE_MONSTERS = 64;

    static final int MAX_ENGAGED_MONSTERS = 32;

    private int maxAliveMonsters = MAX_ALIVE_MONSTERS, maxEngagedMonsters = MAX_ENGAGED_MONSTERS;
    static final int MAX_WAVE_SPAWNS_PER_TICK = 4;
    /** Administrative spawns use the same ring policy as a wave, never an unbounded radius. */
    static final float MAX_ADMIN_SPAWN_RADIUS = 128;
    /** Spawn the static prop authored by a native actor-item use. */
    public int spawnItemActor(ActorState player, SceneContent.Spec actor, int stamp) {
        return spawns.itemActor(player, actor, stamp);
    }

    public int liftItem(ActorState player, SceneContent.Spec lift, int stamp) {
        return spawns.liftItem(player, lift, stamp);
    }

    public void soloRewards(boolean value) {
        spawns.soloRewards(value);
    }

    public boolean soloRewards() {
        return spawns.soloRewards();
    }

    /** Deployment scene bounds; applied before the scene admits players. */
    void limits(int aliveMonsters, int engagedMonsters) {
        if (aliveMonsters < 1 || engagedMonsters < 1 || engagedMonsters > aliveMonsters)
            throw new IllegalArgumentException("Invalid monster limits");
        maxAliveMonsters = aliveMonsters;
        maxEngagedMonsters = engagedMonsters;
    }

    int maxAliveMonsters() {
        return maxAliveMonsters;
    }

    int maxEngagedMonsters() {
        return maxEngagedMonsters;
    }
    /** Test seam: the authored signal dispatch now lives in {@link SceneLogic}. */
    void signal(String tag, String name, int stamp, String source) {
        logic.signal(tag, name, stamp, source);
    }

    void generate(SceneEntity pad, int stamp) {
        spawns.generate(pad, stamp);
    }

    public void discard(int id) {
        var entity = entities.get(id);
        if (entity != null) unlink(entity);
    }
    /** Native collision bit 1 << 13 ("lift" in the 2026 mask.properties registry): the served
     *  Lift Barriers state exactly this bit, and the 2026 lift base adds it to thrown and
     *  resting collision masks, so thrown lifts stop at closed barriers (see the archive's
     *  vendored {@code Lift} base and LiftBarrierProbe). Carriers are stopped by the pawn rule
     *  in {@link #penetration}, because the raw mask test alone never blocks them: the pawn mask
     *  lacks the bit and a carried lift's own collision drops to 0 in 2026. */
    static final int LIFT_COLLISION = 8192;

    static final Object POINT =
            new FireCatalog.DataValue("com.threerings.tudey.shape.config.ShapeConfig$Point", Map.of());

    private final SceneContent content;
    private final CollisionMap terrain;
    private final SceneActions actions;
    private ActorState entranceOverride;

    public ActorState defaultEntrance() {
        return entranceOverride;
    }

    private final SceneCollision staticCollision;
    private final int pawnCollisionMask;
    private final Map<Integer, SceneEntity> entities = new LinkedHashMap<>();
    /** Native prop interactions: the placeable entry key is the prompt target, not an actor. */
    private final List<SceneContent.Entry> interactionPoints = new ArrayList<>();

    private final MovementSystem movementSystem = new MovementSystem(this);
    private final CombatSystem combatSystem = new CombatSystem(this);
    private final StatusSystem statusSystem = new StatusSystem(this);

    SceneEntity entity(int id) {
        return entities.get(id);
    }

    org.tortodrone.core.world.CollisionMap terrain() {
        return terrain;
    }

    SceneCollision staticCollision() {
        return staticCollision;
    }
    /** The client's {@code tudey/scene.properties elevation_scale} when the map omits it. The
     *  installed build ships no such file, so the accessor default 0.5 is what it resolves. */
    static final float DEFAULT_ELEVATION_SCALE = .5f;

    /** World z of the floor under a point, from the native tile elevation of the scene pack.
     *  Knights carry no z on the wire: the client resolves the floor itself, so a server-published
     *  z is absolute world space and must add this. A point with no tile stays at zero. */
    float floorZ(float x, float y) {
        int elevation = staticCollision.floorElevationAt(x, y);
        return elevation == 0
                ? 0
                : elevation * content.stats().getOrDefault("player.elevation-scale", DEFAULT_ELEVATION_SCALE);
    }

    int pawnCollisionMask() {
        return pawnCollisionMask;
    }

    SceneContent content() {
        return content;
    }

    List<ActorState> occupants() {
        return players;
    }

    ScenePathBudget pathBudget() {
        return pathBudget;
    }

    MonsterMetrics monsterMetrics() {
        return monsterMetrics;
    }

    java.util.random.RandomGenerator random() {
        return random;
    }

    /** A live generator carrying the given actor tag, or null when the scene authors none. */
    SceneEntity randomTagged(String tag) {
        var tagged = new ArrayList<SceneEntity>();
        for (var entity : entityValues())
            if (entity.destroyed == Integer.MAX_VALUE
                    && entity.kind.equals("Generator")
                    && Arrays.asList(entity.spec.text("tags", "").split(",")).contains(tag)) tagged.add(entity);
        return tagged.isEmpty() ? null : tagged.get(random.nextInt(tagged.size()));
    }

    List<SceneEntity> candidatesNear(float minX, float minY, float maxX, float maxY) {
        return collisions.candidates(minX, minY, maxX, maxY);
    }

    void moved(SceneEntity entity) {
        collisions.moved(entity);
    }

    boolean hasEntity(int id) {
        return entities.containsKey(id);
    }

    boolean targetablePlayer(int id) {
        return callbacks.targetablePlayer(id);
    }

    int lastStamp() {
        return lastStamp;
    }

    boolean spatialQuery() {
        return spatialQuery;
    }

    List<SceneEntity> spatialNear(float minX, float minY, float maxX, float maxY) {
        return collisions.near(minX, minY, maxX, maxY);
    }

    SceneActions actions() {
        return actions;
    }

    void fireAttack(ActorState actor, FireCatalog.Action action) {
        callbacks.fireAttack(actor, action);
    }

    void hurtForCombat(SceneEntity entity, float amount, int stamp, boolean react, boolean major) {
        damageSystem.hurt(entity, amount, stamp, react, major);
    }

    void damagePlayer(PlayerHit hit) {
        callbacks.damagePlayer(hit);
    }

    boolean startConversationSink(SceneConversation conversation, ActorState source, int stamp, int target) {
        return callbacks.startConversation(conversation, source, stamp, target);
    }

    boolean requestFloorAdvance(ActorState player, ActorState source, int stamp) {
        return callbacks.requestFloorAdvance(player, source, stamp);
    }

    boolean applyMemory(ActorState player, KnightMemory operation, ActorState source, int stamp) {
        return callbacks.applyMemory(player, operation, source, stamp);
    }

    void fireEffectSink(StarterCatalog.Model config, ActorState source, int stamp) {
        callbacks.fireEffect(config, source, stamp);
    }

    void fireChatSink(SceneEffect.Chat chat, StarterCatalog.Model config, ActorState source, int stamp) {
        callbacks.fireChat(chat, config, source, stamp);
    }

    boolean applyPawnStatusSink(int actor, SceneActions.PawnStatus operation, int stamp) {
        return callbacks.applyPawnStatus(actor, operation, stamp);
    }

    void impulsePlayer(int actor, KnightCombat.Impulse impulse) {
        callbacks.impulsePlayer(actor, impulse);
    }

    void combatEvent(SceneCombatEvent event) {
        callbacks.combatEvent(event);
    }

    /** Resolve shared loot for this floor: the catalogue, the floor's depth, and the native
     *  difficulty reward scale this instance's mission applies to {@code modifyForDifficulty} ladders. */
    void world(LootCatalog loot, int depth, float rewardScale) {
        this.loot = java.util.Objects.requireNonNull(loot);
        this.depth = depth;
        this.rewardScale = rewardScale;
    }

    LootCatalog loot() {
        return loot;
    }

    int depth() {
        return depth;
    }

    float rewardScale() {
        return rewardScale;
    }

    /** Run a shared loot table: one award set, or one per member for a native per-member spawn. */
    boolean dropLoot(String table, float x, float y, float rotation, int stamp, boolean perMember) {
        return spawns.loot(table, x, y, rotation, stamp, perMember);
    }

    /** A destroyed block's shared loot, keyed by its native config name. */
    void dropBlockLoot(SceneEntity block, int stamp) {
        spawns.blockLoot(block, stamp);
    }

    /** A destroyed mineral node spawns its theme's standing deposit at the block's position. */
    void dropMineralNode(SceneEntity block, int stamp) {
        spawns.mineral(block, stamp);
    }

    /** Whether a standing deposit can be lifted into slot 5 by this actor. */
    boolean liftableMineral(int id) {
        var e = entities.get(id);
        return e != null && e.mineral != null && e.destroyed == Integer.MAX_VALUE && e.carrier == 0 && e.flags == 0;
    }

    /** Lift a standing mineral into the knight's slot 5; the actor is consumed. */
    org.tortodrone.core.world.MineralCarry takeMineral(int id, ActorState player, int stamp) {
        var e = entities.get(id);
        if (e == null || e.mineral == null || e.destroyed != Integer.MAX_VALUE || e.carrier != 0 || e.flags != 0)
            return null;
        e.destroyed = stamp;
        return e.mineral;
    }

    /** Toss a carried mineral one native Toss Distance ahead of the knight. */
    void dropMineral(org.tortodrone.core.world.MineralCarry carry, ActorState player, int stamp) {
        if (carry != null) spawns.dropMineral(carry, player, stamp);
    }

    void fireDeathAction(SceneEntity entity, String graph) {
        try {
            callbacks.fireAttack(entity.snapshot(), FireCatalog.actionJson(graph));
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid prepared monster death action", invalid);
        }
    }

    boolean lightsOil(Object damage) {
        return pots.lightsOil(damage);
    }

    void lightOil(SceneEntity entity, int stamp) {
        pots.lightOil(entity, stamp);
    }

    void dropHeart(SceneEntity entity, int stamp) {
        hearts.drop(entity, stamp);
    }

    /** A sized monster's native Treasure/Health/Monster Health entry. */
    void dropMonsterHearts(SceneEntity entity, int stamp, String size) {
        hearts.monster(entity, stamp, size);
    }

    void linkLater(SceneEntity target, int stamp, boolean ghost) {
        links.addLast(new Link(target, stamp, ghost));
    }

    float spatialReach() {
        return collisions.reach();
    }

    java.util.Collection<SceneEntity> entityValues() {
        return entities.values();
    }

    boolean activePlayer(int id) {
        return callbacks.activePlayer(id);
    }

    /** An authenticated occupant in the current scene tick, never an arbitrary numeric id. */
    boolean isPlayerActor(int id) {
        for (var player : players) if (player.id() == id) return true;
        return false;
    }

    /** Player-side and allied-monster sources never hurt allies; allied monsters never hurt players. */
    boolean friendlyFire(int owner, SceneEntity source, boolean targetPlayer, int target) {
        boolean playerSide = isPlayerActor(owner);
        if (!playerSide && source != null && !source.kind.equals("Monster"))
            playerSide = (source.kind.equals("Bomb") || liftKind(source.kind))
                    && (isPlayerActor(source.owner) || isPlayerActor(owner));
        boolean allySource = source != null && source.kind.equals("Monster")
                ? source.allied
                : source == null && entities.containsKey(owner) && entities.get(owner).allied;
        if (!playerSide && !allySource) return false;
        if (targetPlayer) return allySource;
        var victim = entities.get(target);
        return victim != null && victim.kind.equals("Monster") && victim.allied;
    }

    boolean friendlyFire(int source, boolean targetPlayer, int target) {
        return friendlyFire(source, entities.get(source), targetPlayer, target);
    }

    boolean pickupEligible(int id, SceneContent.Spec spec) {
        return callbacks.pickupEligible(id, spec);
    }

    boolean healPlayer(int id, int amount) {
        return callbacks.healPlayer(id, amount);
    }
    /** Interactive props, doors and lifts are the only entities an interaction scan reads. */
    private final ArrayDeque<SceneEntity> pendingActors = new ArrayDeque<>();

    private record SpawnSource(SceneEntities scene, int id, int faction, String identity) {}

    private final Map<SceneEntity, List<SceneEntity>> arsenalProps = new LinkedHashMap<>();
    private int nextId = 1_000_000_000, lastStamp;
    private long entityOrder;
    private final ScenePathBudget pathBudget;
    private final MonsterMetrics monsterMetrics = new MonsterMetrics();
    private final boolean spatialQuery;
    private final java.util.random.RandomGenerator random;
    /** Catalogue for wave spawns; an empty catalogue refuses every type id. */
    final MonsterCatalog monsters;
    /** Shared loot graphs; an empty catalogue leaves every drop rule inactive. */
    private LootCatalog loot = LootCatalog.empty();
    /** The floor's depth; loot bands and health values resolve at this number. */
    private int depth;
    /** Native difficulty reward scale for value ladders that opt into {@code modifyForDifficulty}. */
    private float rewardScale = 1f;

    private long generation = 1;

    private record Link(SceneEntity entity, int stamp, boolean ghost) {}

    private final ArrayDeque<Link> links = new ArrayDeque<>();
    /** A knight hit; impulse is the region's DamageImpulse, applied only if the hit lands. */
    public record PlayerHit(
            int actor, Object damage, int timestamp, int source, float multiplier, KnightCombat.Impulse impulse) {
        public PlayerHit(int actor, Object damage, int timestamp, int source, float multiplier) {
            this(actor, damage, timestamp, source, multiplier, null);
        }

        public PlayerHit(int actor, Object damage, int timestamp, int source) {
            this(actor, damage, timestamp, source, 1);
        }
    }

    private final SceneCallbacks callbacks = new SceneCallbacks();

    public void playerDamage(java.util.function.BiConsumer<Integer, Object> damage) {
        callbacks.playerDamage(damage);
    }

    public void playerHits(java.util.function.Consumer<PlayerHit> damage) {
        callbacks.playerHits(damage);
    }

    public void feedback(java.util.function.Consumer<SceneCombatEvent> value) {
        callbacks.feedback(value);
    }

    public void playerHeal(java.util.function.BiPredicate<Integer, Integer> heal) {
        callbacks.playerHeal(heal);
    }

    public void playerActive(java.util.function.IntPredicate predicate) {
        callbacks.playerActive(predicate);
    }

    public void pickupEligible(java.util.function.BiPredicate<Integer, SceneContent.Spec> predicate) {
        callbacks.pickupEligible(predicate);
    }

    public void playerTargetable(java.util.function.IntPredicate predicate) {
        callbacks.playerTargetable(predicate);
    }

    public void playerImpulse(java.util.function.BiConsumer<Integer, KnightCombat.Impulse> callback) {
        callbacks.playerImpulse(callback);
    }

    public void attacks(java.util.function.BiConsumer<ActorState, FireCatalog.Action> fire) {
        callbacks.attacks(fire);
    }

    public void pawnStatuses(SceneCallbacks.PawnStatusSink sink) {
        callbacks.pawnStatuses(sink);
    }

    public void conversations(SceneCallbacks.ConversationSink sink) {
        callbacks.conversations(sink);
    }

    public void dialogClears(SceneCallbacks.DialogClearSink sink) {
        callbacks.dialogClears(sink);
    }

    public void conversationJumps(SceneCallbacks.ConversationJumpSink sink) {
        callbacks.conversationJumps(sink);
    }

    public void missionCompletions(SceneCallbacks.MissionCompleteSink sink) {
        callbacks.missionCompletions(sink);
    }

    boolean requestConversationJump(ActorState player, String node, int stamp) {
        return callbacks.jumpConversation(player, node, stamp);
    }

    boolean requestMissionCompletion(ActorState player, String missionId, int stamp) {
        return callbacks.completeMission(player, missionId, stamp);
    }

    public void effects(SceneCallbacks.EffectSink sink) {
        callbacks.effects(sink);
    }

    public void chats(SceneCallbacks.ChatSink sink) {
        callbacks.chats(sink);
    }

    public void floorAdvances(SceneCallbacks.FloorAdvanceSink sink) {
        callbacks.floorAdvances(sink);
    }

    public void memories(SceneCallbacks.MemorySink sink) {
        callbacks.memories(sink);
    }

    public void objectives(SceneCallbacks.ObjectiveSink sink) {
        callbacks.objectives(sink);
    }

    private List<ActorState> players = List.of();

    public SceneEntities(SceneContent content, CollisionMap terrain) {
        this(content, terrain, SceneCollision.empty());
    }

    public SceneEntities(SceneContent content, CollisionMap terrain, SceneCollision staticCollision) {
        this(content, terrain, staticCollision, new Random());
    }

    public SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random) {
        this(content, terrain, staticCollision, random, true);
    }
    /** The linear path exists only for the differential harness and the one-release rollback. */
    SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random,
            boolean spatialQuery) {
        this(content, terrain, staticCollision, random, spatialQuery, SceneClock.now());
    }
    /** Explicit creation stamp so the differential harness can replay identical instances. */
    SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random,
            boolean spatialQuery,
            int stamp) {
        this(content, terrain, staticCollision, random, spatialQuery, stamp, MonsterCatalog.empty());
    }
    /** Fixed path-budget clock for deterministic differential replays. */
    SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random,
            boolean spatialQuery,
            int stamp,
            java.util.function.LongSupplier pathClock) {
        this(content, terrain, staticCollision, random, spatialQuery, stamp, MonsterCatalog.empty(), pathClock);
    }

    SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random,
            boolean spatialQuery,
            int stamp,
            MonsterCatalog monsters) {
        this(content, terrain, staticCollision, random, spatialQuery, stamp, monsters, null);
    }
    /** A fixed budget clock keeps the differential replay independent of wall-clock admission. */
    SceneEntities(
            SceneContent content,
            CollisionMap terrain,
            SceneCollision staticCollision,
            java.util.random.RandomGenerator random,
            boolean spatialQuery,
            int stamp,
            MonsterCatalog monsters,
            java.util.function.LongSupplier pathClock) {
        pathBudget = pathClock == null ? new ScenePathBudget() : new ScenePathBudget(pathClock);
        this.random = Objects.requireNonNull(random);
        this.spatialQuery = spatialQuery;
        this.monsters = Objects.requireNonNull(monsters);
        this.content = content;
        this.terrain = terrain;
        this.staticCollision = Objects.requireNonNull(staticCollision);
        pawnCollisionMask = Math.round(
                content.stats().getOrDefault("player.collision-mask", SceneContent.DEFAULT_PLAYER_COLLISION_MASK));
        var rules = new ArrayList<SceneActions.Rule>();
        for (var binding : content.entries()) {
            if (binding.spec().text("kind", "").equals("SceneAnchor")) {
                logic.anchor(binding);
            } else if (binding.spec().text("kind", "").equals("SceneTrigger")) {
                try {
                    rules.add(SceneActions.rule(binding));
                } catch (java.io.IOException invalid) {
                    throw new IllegalArgumentException("Invalid scene handler", invalid);
                }
            } else if (binding.spec().text("kind", "").equals("SceneInteraction")) interactionPoints.add(binding);
            else if (binding.spec().text("kind", "").equals("SceneHazard")) {
                // A native prop hazard (the Gloaming Wildwoods brambles) is scene geometry the
                // client already draws, so it never becomes an actor: only its damage is served.
            } else spawn(binding, binding.spec(), null, stamp);
        }
        actions = new SceneActions(
                rules,
                logic::signalSink,
                random,
                logic::destroyTagged,
                spawns::scripted,
                logic::applyPawnStatuses,
                logic::startConversation,
                logic::sourceEffect,
                logic::nextFloor,
                logic::setMemory);
        actions.nearestSignals(logic::nearestSignal);
        actions.targets(logic::variableTargets);
        actions.sourceSignals(logic::sourceSignal);
        actions.entrances((target, time, source, activator) -> {
            var resolved = logic.variableTargets(target, time, source, activator);
            if (resolved.isEmpty()) return false;
            var point = logic.scriptSource(resolved.getFirst(), time);
            if (point == null) return false;
            // Never accept a checkpoint outside the authoritative floor/collision.
            if (!terrain.walkable(point.x(), point.y())
                    || !walkable(point.x(), point.y(), point.id())
                    || staticCollision
                            .penetration(
                                    pawnCollisionMask,
                                    point.x(),
                                    point.y(),
                                    ScenePortals.PAWN_RADIUS,
                                    disabledCollisionSources())
                            .present()) return false;
            entranceOverride = point;
            return true;
        });
        actions.sourceDestruction((time, source) -> {
            if (!source.startsWith("actor:")) return false;
            int id;
            try {
                id = Integer.parseInt(source.substring(6));
            } catch (NumberFormatException invalid) {
                return false;
            }
            var target = entities.get(id);
            if (target == null) return false;
            if (target.destroyed == Integer.MAX_VALUE) {
                target.destroyed = time;
                target.scriptDestroyed = true;
                target.status.clear();
                target.path = List.of();
                target.impulse = null;
            }
            return true;
        });
        actions.variables(logic::setVariable, logic::variable);
        actions.dialogClears((only, time, source, activator) -> {
            if (logic.scriptSource(source, time) == null) return false;
            int target = 0;
            if (only) {
                var player = players.stream()
                        .filter(p -> activator.equals("actor:" + p.id()) && callbacks.activePlayer(p.id()))
                        .findFirst()
                        .orElse(null);
                if (player == null) return true;
                target = player.id();
            }
            return callbacks.clearDialog(target, time);
        });
        actions.conversationJumps(logic::conversationJump);
        actions.missionCompletions(logic::completeMission);
        actions.gameplayEffects(logic::gameplayEffect);
        actions.chats(logic::actorChat);
        actions.impulses((operation, time, source) -> {
            var origin = logic.scriptSource(source, time);
            if (origin == null) return false;
            impulse(operation.config(), origin.x(), origin.y(), origin.rotation(), time, 0);
            return true;
        });
        actions.objectives((operation, time, source, activator) -> {
            var player = players.stream()
                    .filter(p -> activator.equals("actor:" + p.id()) && callbacks.activePlayer(p.id()))
                    .findFirst()
                    .orElse(null);
            var origin = logic.scriptSource(source, time);
            return player != null && origin != null && callbacks.applyObjective(player, operation, origin, time);
        });
        actions.tableSpawns(logic::tableSpawn);
        boolean startup = false;
        for (var entry : content.entries())
            if (entry.spec().flag("scene-startup", false)) {
                startup = true;
                actions.signal(entry.spec().text("watch-tag", ""), "startup", stamp, "entry:" + entry.key());
            }
        if (startup) actions.advance(stamp);
        // A placed station's interaction region and animated switch share an entry key.
        for (var zone : entities.values())
            if (zone.spec.flag("arsenal-zone", false))
                arsenalProps.put(
                        zone,
                        entities.values().stream()
                                .filter(e -> e != zone
                                        && e.kind.equals("Switch")
                                        && e.binding.key().equals(zone.binding.key()))
                                .toList());
    }
    /** Insertion assigns the deterministic order the spatial query returns candidates in. */
    void insert(SceneEntity entity) {
        entity.order = ++entityOrder;
        entities.put(entity.id, entity);
        collisions.add(entity);
        interactions.add(entity);
        if (entity.kind.equals("Monster")) monsterMetrics.spawned();
    }

    void unlink(SceneEntity entity) {
        if (entities.remove(entity.id) != null && entity.kind.equals("Monster")) monsterMetrics.despawned();
        interactions.remove(entity);
        collisions.remove(entity);
    }

    SceneEntity spawn(SceneContent.Entry binding, SceneContent.Spec spec, SceneEntity pad, int stamp) {
        String nativeType = spec.text("native-type", "");
        String kind = nativeType.substring(nativeType.lastIndexOf('.') + 1);
        if (!SUPPORTED.contains(kind)) throw new IllegalArgumentException("Unsupported prepared scene actor: " + kind);
        var entity = new SceneEntity(nextId++, stamp, binding, spec, pad, content);
        insert(entity);
        if (kind.equals("Monster") && spec.integer("activate-time", 0) > 0) entity.activity = 3;
        if (kind.equals("Generator") && !spec.child().fields().isEmpty()) {
            generate(entity, stamp);
        }
        return entity;
    }

    @Override
    public boolean spawnPickup(StarterCatalog.Model specification, float x, float y, float rotation, int stamp) {
        return spawns.pickup(specification, x, y, rotation, stamp);
    }

    @Override
    public Object sceneActorSource(int source) {
        return spawns.sceneActorSource(source);
    }

    @Override
    public boolean spawnSceneActor(String template, float x, float y, float rotation, int stamp, Object source) {
        return spawns.sceneActor(template, x, y, rotation, stamp, source);
    }
    // Negative handlers describe placed entry interactions, not additional visible actors.
    public List<ActorState> actors() {
        return entities.values().stream()
                .filter(e -> !e.entrySource())
                .map(SceneEntity::snapshot)
                .toList();
    }
    /** Authored native elevator platforms bridge their floor shaft. A pawn body of radius r can
     *  reach a platform whose edge is up to 2r away, so movement treats that bridged footprint as
     *  supported instead of rejecting the authored gap between the pit rim and the platform. */
    public boolean elevatorFloor(float x, float y) {
        return elevatorSystem.floor(x, y);
    }

    public ActorState actor(int id) {
        var e = entities.get(id);
        return e == null || e.destroyed != Integer.MAX_VALUE ? null : e.snapshot();
    }

    public SceneContent.Spec specification(int id) {
        var e = entities.get(id);
        return e == null || e.destroyed != Integer.MAX_VALUE ? null : e.spec;
    }
    /** Test seam: the immutable parsed behaviour shared by every instance of this spec. */
    PreparedActor prepared(int id) {
        var e = entities.get(id);
        return e == null ? null : e.prepared;
    }
    /** Test seam: current activation band for a live entity. */
    SceneMonsterBand band(int id) {
        var e = entities.get(id);
        return e == null ? null : e.band;
    }
    /** Test seam: effective scheduling policy for a live entity. */
    MonsterArchetype archetype(int id) {
        var e = entities.get(id);
        return e == null ? null : e.archetype;
    }
    /** Test seam: effective activation radius for a live entity. */
    float activationRadius(int id) {
        var e = entities.get(id);
        return e == null ? 0 : e.activationRadius;
    }
    /** Test seam: effective leash radius for a live entity (zero means unleased). */
    float leashRadius(int id) {
        var e = entities.get(id);
        return e == null ? 0 : e.leashRadius;
    }
    /** Read-only counters for one scene; gauges are computed from live monsters. */
    MonsterMetrics.Snapshot metrics() {
        int total = 0, awake = 0, engaged = 0;
        var byType = new TreeMap<String, Integer>();
        for (var e : entities.values())
            if (e.kind.equals("Monster") && e.destroyed == Integer.MAX_VALUE) {
                total++;
                if (e.band != SceneMonsterBand.DORMANT) awake++;
                if (e.band == SceneMonsterBand.ENGAGED) engaged++;
                byType.merge(e.monsterType.isBlank() ? "placed" : e.monsterType, 1, Integer::sum);
            }
        return monsterMetrics.snapshot(total, awake, engaged, byType, pathBudget.queued(), pathBudget.dropped());
    }

    void tickDuration(long nanos) {
        monsterMetrics.tick(nanos);
    }
    /** Test seam: A* searches admitted in the most recent tick. */
    int pathSearches() {
        return pathBudget.granted();
    }

    int pathQueued() {
        return pathBudget.queued();
    }

    public ActorState station(String kind) {
        return entities.values().stream()
                .filter(e -> e.spec.text("town-kind", "").equals(kind) && e.destroyed == Integer.MAX_VALUE)
                .map(SceneEntity::snapshot)
                .findFirst()
                .orElse(null);
    }
    /** Called only after the scene validates the knight's interaction intent. */
    public void openArsenal(int id, int stamp) {
        var props = arsenalProps.get(entities.get(id));
        if (props != null) for (var prop : props) if (prop.state == 0) setSwitch(prop, 1, stamp);
    }

    public boolean carry(int id, ActorState player, int stamp) {
        var e = entities.get(id);
        if (e == null || !liftKind(e.kind) || e.destroyed != Integer.MAX_VALUE || (e.flags & 12) != 0) return false;
        e.carrier = e.owner = player.id();
        e.ownerOid = player.clientOid();
        e.dropPoint = null;
        e.flags |= 8;
        return true;
    }

    public int vial(ActorState player, SceneContent.Spec item, int stamp) {
        var fields = new TreeMap<>(item.section("lift.").fields());
        fields.put("destroy-on-land", "true");
        var binding = new SceneContent.Entry(
                "item:" + nextId, player.x(), player.y(), player.rotation(), new SceneContent.Spec(fields));
        var e = spawn(binding, binding.spec(), null, stamp);
        e.vial = item;
        if (!carry(e.id, player, stamp)) {
            unlink(e);
            return 0;
        }
        return e.id;
    }

    public boolean canThrow(int id) {
        return lifts.canThrow(id);
    }

    public boolean prepareDrop(int id, ActorState player) {
        return lifts.prepareDrop(id, player);
    }

    public void throwLift(int id, ActorState player, int stamp) {
        lifts.throwLift(id, player, stamp);
    }

    public void dropLift(int id, ActorState player, int stamp) {
        lifts.dropLift(id, player, stamp);
    }

    public void releaseLifts(int player, int stamp) {
        lifts.releaseLifts(player, stamp);
    }

    public List<Pickup> takePickups(int player) {
        return interactions.takePickups(player);
    }

    public List<Pickup> pendingPickups(int player) {
        return interactions.pendingPickups(player);
    }

    public int heatClaim(int player, int actor) {
        return interactions.heatClaim(player, actor);
    }

    public boolean activateHeat(int player, int actor) {
        return interactions.activateHeat(player, actor);
    }

    public void reconsiderPickups(int player) {
        interactions.reconsider(player);
    }

    public void completePickup(int player, int actor, boolean success) {
        interactions.complete(player, actor, success);
    }

    public void cancelClaims(int player) {
        interactions.cancel(player);
    }

    public int interactionDuration(int id) {
        return interactions.duration(id);
    }

    public int interactionDuration(InteractionState prompt) {
        return interactions.duration(prompt);
    }

    public InteractionState interaction(float x, float y, float rotation) {
        return interactions.interaction(x, y, rotation, 0, 0);
    }
    /** Carried keys can address only a compatible closed door in this scene. */
    public InteractionState interaction(float x, float y, float rotation, int owner, int lift) {
        return interactions.interaction(x, y, rotation, owner, lift);
    }

    /** Native prop interaction points, addressed by their own placeable entry key. */
    List<SceneContent.Entry> interactionPoints() {
        return interactionPoints;
    }
    /** Run the authored interaction graph for one native entry, as the knight that asked. */
    boolean interact(String entryKey, int player, int stamp) {
        var entry = interactionPoints.stream()
                .filter(point -> point.key().equals(entryKey))
                .findFirst()
                .orElse(null);
        if (entry == null) return false;
        if (players.stream().noneMatch(p -> p.id() == player)) return false;
        String graph = entry.spec().text("interaction-graph", "");
        // A native ForceClientAction has no server-side graph: the press itself is the outcome and
        // the connection that asked receives the command.
        if (graph.isEmpty())
            return !entry.spec().text("interaction-command", "").isEmpty();
        SceneActions.Action action;
        try {
            action = SceneActions.parse(graph);
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid interaction action graph", invalid);
        }
        return actions.perform(action, stamp, "entry:" + entryKey, "actor:" + player);
    }

    /**
     * Run the interaction graph a native actor config carries on itself, as the knight that asked.
     *
     * <p>An actor is not a placeable: the stock configs that speak an {@code ActorChat} keep the
     * handler on the actor config, whose target is the actor itself, so the actor is the source.
     */
    boolean interactActor(int id, int player, int stamp) {
        var spec = specification(id);
        if (spec == null) return false;
        String graph = spec.text("interaction-graph", "");
        // A native ForceClientAction prompt: the press is answered with a client command instead
        // of a server-side graph, so there is nothing to run here.
        if (graph.isEmpty()) return !spec.text("interaction-command", "").isEmpty();
        if (players.stream().noneMatch(p -> p.id() == player)) return false;
        SceneActions.Action action;
        try {
            action = SceneActions.parse(graph);
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid actor interaction action graph", invalid);
        }
        return actions.perform(action, stamp, "actor:" + id, "actor:" + player);
    }

    /** The native controller command a scene actor's own prompt forces, or null. */
    String controllerCommand(int id) {
        var spec = specification(id);
        return spec == null ? null : controllerCommand(spec);
    }

    /** The native controller command one addressed prop entry forces, or null. */
    String controllerCommand(String entryKey) {
        // A plain Optional cannot carry a null command, and every prop without an authored
        // ForceClientAction has none: the mapped stream threw instead of answering null.
        for (var point : interactionPoints) if (point.key().equals(entryKey)) return controllerCommand(point.spec());
        return null;
    }

    /** The prepared behaviour of one native prop interaction entry, or null. */
    SceneContent.Spec entrySpecification(String entryKey) {
        for (var point : interactionPoints) if (point.key().equals(entryKey)) return point.spec();
        return null;
    }

    private static String controllerCommand(SceneContent.Spec spec) {
        String command = spec.text("interaction-command", "");
        return command.isEmpty() ? null : command;
    }

    void drainPending() {
        for (int count = pendingActors.size(); count > 0; count--) {
            var entity = pendingActors.removeFirst();
            insert(entity);
        }
    }

    void tickPlayers(List<ActorState> players) {
        this.players = players;
    }

    void beginCombatTick(int engaged) {
        combatSystem.beginTick(engaged);
    }

    void advanceWaves(int stamp) {
        waveSystem.advance(stamp);
    }
    /** Bounds a station's interaction prompt to the same reach the native prompt uses. */
    void tickStations(int stamp, List<ActorState> players) {
        for (var station : arsenalProps.entrySet()) {
            var zone = station.getKey();
            // Proximity retains an interacted station; it must not open a closed one.
            // Include the prompt's forward reach so opening from the edge cannot
            // immediately close it again on the next simulation tick.
            float reach = Math.max(
                    ScenePortals.PAWN_RADIUS,
                    zone.spec.number("interaction-radius", .4f)
                            + zone.spec.number("interaction-expansion", 0)
                            + (float) Math.hypot(
                                    zone.spec.number("interaction-offset-x", .7f),
                                    zone.spec.number("interaction-offset-y", 0)));
            if (players.stream().noneMatch(p -> zone.spec.contains(zone.x, zone.y, zone.rotation, p.x(), p.y(), reach)))
                for (var prop : station.getValue()) if (prop.state != 0) setSwitch(prop, 0, stamp);
        }
    }

    void drainLinks(int stamp) {
        while (!links.isEmpty() && links.peekFirst().stamp() <= stamp) {
            var link = links.removeFirst();
            damageSystem.clearLinks(link.entity(), stamp, link.ghost());
        }
    }

    float advanceClock(int stamp) {
        float elapsed = lastStamp == 0 ? 0 : Math.min(.25f, (stamp - lastStamp) / 1000f);
        lastStamp = stamp;
        pathBudget.begin(stamp);
        return elapsed;
    }

    void shutdownEntity(SceneEntity e, int stamp) {
        logic.shutdown(e, stamp);
    }

    void deactivateEntity(SceneEntity e) {
        logic.deactivate(e);
    }

    void retainActionSources() {
        logic.retainSources(actions);
    }

    void advanceElevator(SceneEntity e, int stamp, List<ActorState> players) {
        elevatorSystem.advance(e, stamp, players);
    }

    void collectPickup(SceneEntity e, List<ActorState> players) {
        interactions.collect(e, players);
    }

    void tickStatus(SceneEntity e, int stamp, float elapsed) {
        statusSystem.tick(e, stamp, elapsed);
    }

    int engagedMonsters() {
        return (int) entities.values().stream()
                .filter(e -> e.kind.equals("Monster")
                        && e.destroyed == Integer.MAX_VALUE
                        && e.band == SceneMonsterBand.ENGAGED)
                .count();
    }
    /** One simulation tick of the shared entity model; the tick body lives in SceneTick. */
    public void advance(int stamp, List<ActorState> occupants) {
        tick.advance(stamp, occupants);
    }

    public int spawnMonsters(String reference, float x, float y, float rotation, int count, float radius, int stamp)
            throws java.io.IOException {
        return spawns.monsters(reference, x, y, rotation, count, radius, stamp);
    }
    /** Current scene generation. A wave created for an older generation is dropped, never replayed. */
    public long generation() {
        return generation;
    }
    /** Register a wave for this scene generation. Unknown or unsupported types fail before creation. */
    public void addWave(MonsterGroup group) {
        waveSystem.add(group);
    }

    int waveSpawned(String id) {
        return waveSystem.spawned(id);
    }

    int waveAlive(String id) {
        return waveSystem.alive(id);
    }

    boolean waveCleared(String id) {
        return waveSystem.cleared(id);
    }

    int liveMonsters() {
        return waveSystem.liveMonsters();
    }
    /** Immediate removal without death actions; status, paths, claims and source effects are cleared. */
    void despawn(SceneEntity entity) {
        actions.cancelSource("actor:" + entity.id);
        entity.status.clear();
        entity.path = List.of();
        entity.impulse = null;
        entity.target = 0;
        entity.targetMode = null;
        entity.targetModeUpdate = false;
        entity.flags = 0;
        entity.claim = 0;
        entity.claimTaken = false;
        entity.suction = false;
        entity.carrier = 0;
        entity.owner = 0;
        entity.ownerOid = 0;
        unlink(entity);
        logic.deactivate(entity);
    }

    /** Move to a later scene generation, removing every wave and wave actor that cannot belong to it. */
    public void generation(long next) {
        if (next <= generation) throw new IllegalArgumentException("Scene generation must move forward");
        if (next == Long.MAX_VALUE) throw new IllegalArgumentException("Scene generation is exhausted");
        waveSystem.retain(next);
        generation = next;
    }
    /** Secondary burn/spasm damage retains its collision mask and excludes the affected source. */
    public void statusPulse(int source, SceneStatus.Pulse pulse, float x, float y, int stamp) {
        statusSystem.pulse(source, pulse, x, y, stamp);
    }

    void liftTick(SceneEntity e, int stamp, float elapsed, List<ActorState> players) {
        lifts.lift(e, stamp, elapsed, players);
    }

    void scriptedMovement(SceneEntity e, int stamp, float elapsed) {
        movementSystem.scriptedMovement(e, stamp, elapsed);
    }
    /** Per attack slot, the damage circle radius its first fire action can reach. A
     *  monster that stops at the native targeting range can be unable to land a melee
     *  region whose circle is smaller than that range (the Jelly Cube stops at
     *  1.9997 edge while its resolved Medium circle reaches 1.5). Cap only that
     *  slot, so a projectile or beam on another slot keeps its full range. */
    /** Export resolution never applies an attack's parameter choices, so the Jelly
     * Roundhouse's fire reference keeps its blank base Shape (Circle 1.0) while every
     * Jelly Cube (Intro) resolves Damage Region=Medium, Circle 1.5. Medium is verified
     * against the installed client's own choice table and matches the archive's
     * identical stripped-RegionConfig reconstruction for the Ice Cube (WORKLOG
     * 2026-10-29 lane/w5-ai). Restore the resolved radius until re-preparation can
     * carry the applied choice in the native bindings. */
    static final String ROUNDHOUSE_MEDIUM_CONFIG = "Character/NPC/Monster/Slime/Jelly Cube (Intro)";

    static final float ROUNDHOUSE_MEDIUM_RADIUS = 1.5f;

    void scriptedProgram(SceneEntity e, int stamp, float elapsed) {
        e.flags &= ~4;
        if (e.scriptStep >= e.program.steps().size()) return;
        var step = e.program.steps().get(e.scriptStep);
        boolean starting = e.scriptStarted == Integer.MIN_VALUE;
        if (starting) {
            e.scriptStarted = stamp;
            e.scriptGoal = null;
            e.path = List.of();
            if (step instanceof SceneScript.Rotate rotate)
                e.scriptRotation = (float) Math.IEEEremainder(
                        rotate.direction()
                                + (rotate.relative() ? e.rotation : 0)
                                + (rotate.variance() == 0 ? 0 : (random.nextFloat() * 2 - 1) * rotate.variance()),
                        2 * Math.PI);
            if (step instanceof SceneScript.Attack attack) beginAttack(e, attack.index(), stamp);
        }
        boolean complete = switch (step) {
            case SceneScript.Wait wait -> stamp - e.scriptStarted > wait.millis();
            case SceneScript.Condition condition ->
                condition.name().isEmpty()
                        || variable(
                                condition.name(),
                                new SceneActions.LogicTarget("source", ""),
                                stamp,
                                "actor:" + e.id,
                                "actor:" + e.id);
            case SceneScript.Move move ->
                movementSystem.scriptMove(e, move.tag(), move.maxPath(), e.spec.number("turn-rate", 0), stamp, elapsed);
            case SceneScript.Rotate ignored ->
                MovementSystem.scriptRotate(e, e.scriptRotation, elapsed, e.spec.number("turn-rate", 0));
            case SceneScript.Action action -> {
                var prepared = e.scriptActions.computeIfAbsent(e.scriptStep, index -> actions.prepare(action.action()));
                actions.perform(prepared, stamp, "actor:" + e.id, "actor:" + e.id);
                yield true;
            }
            case SceneScript.Attack ignored -> {
                if (e.activity >= 4) move(e, stamp, elapsed, players);
                yield e.activity == 0;
            }
            case SceneScript.Goto ignored -> true;
        };
        if (complete) {
            e.scriptStep = step instanceof SceneScript.Goto jump ? jump.step() : e.scriptStep + 1;
            e.scriptStarted = Integer.MIN_VALUE;
            e.scriptGoal = null;
            e.path = List.of();
        }
    }

    void wander(SceneEntity e, int stamp, float elapsed) {
        movementSystem.wander(e, stamp, elapsed);
    }

    List<ActorState> targetCandidates(SceneEntity e, List<ActorState> occupants) {
        return combatSystem.targetCandidates(e, occupants);
    }

    void follow(SceneEntity e, int stamp, float elapsed, List<ActorState> occupants) {
        movementSystem.follow(e, stamp, elapsed, occupants);
    }

    boolean targetActive(ActorState actor) {
        return combatSystem.targetActive(actor);
    }

    void returnHome(SceneEntity e, int stamp, float elapsed) {
        movementSystem.returnHome(e, stamp, elapsed);
    }

    void think(SceneEntity e, int stamp, float elapsed, List<ActorState> occupants) {
        combatSystem.think(e, stamp, elapsed, occupants);
    }

    void move(SceneEntity e, int stamp, float elapsed, List<ActorState> occupants) {
        combatSystem.move(e, stamp, elapsed, occupants);
    }

    private boolean beginAttack(SceneEntity e, int slot, int stamp) {
        return combatSystem.beginAttack(e, slot, stamp);
    }

    private boolean sight(SceneEntity e, float tx, float ty) {
        return combatSystem.sight(e, tx, ty);
    }

    boolean entitySegment(SceneEntity mover, float x, float y, float tx, float ty) {
        return movementSystem.entitySegmentFor(mover, x, y, tx, ty);
    }
    /** Coarse traversal used only to plan a route; movement revalidates at 0.1. */
    boolean planSegment(SceneEntity mover, float x, float y, float tx, float ty) {
        return movementSystem.planSegmentFor(mover, x, y, tx, ty);
    }

    boolean moveEntity(SceneEntity mover, float x, float y) {
        return movementSystem.moveEntity(mover, x, y);
    }

    void cycle(SceneEntity e, int stamp) {
        logic.cycle(e, stamp);
    }

    void switches(SceneEntity e, int stamp, List<ActorState> players) {
        logic.switches(e, stamp, players);
    }

    void entitySignal(SceneEntity target, String name, int stamp) {
        logic.entitySignal(target, name, stamp);
    }

    public boolean elevatorEntry(String key) {
        return elevatorSystem.entry(key);
    }

    public boolean cancelElevator(ElevatorTrip trip, int stamp) {
        return elevatorSystem.cancel(trip, stamp);
    }
    /** The session calls this only after its floor report/preflight succeeds. */
    public boolean dropElevator(ElevatorTrip trip, boolean returning, int stamp) {
        return elevatorSystem.drop(trip, returning, stamp);
    }

    public boolean elevatorReady(ElevatorTrip trip, int stamp) {
        return elevatorSystem.ready(trip, stamp);
    }

    void setSwitch(SceneEntity e, int state, int stamp) {
        logic.setSwitch(e, state, stamp);
    }

    ActorState scriptSource(String source, int stamp) {
        return logic.scriptSource(source, stamp);
    }

    List<ActorState> taggedSources(String tag, int stamp) {
        return logic.taggedSources(tag, stamp);
    }

    ActorState entrySource(SceneContent.Entry binding, int stamp) {
        return logic.entrySource(binding, stamp);
    }

    boolean variable(String name, SceneActions.LogicTarget target, int stamp, String source, String activator) {
        return logic.variable(name, target, stamp, source, activator);
    }

    int effectSourceCount() {
        return logic.effectSourceCount();
    }

    int nextEntityId() {
        return nextId;
    }

    void nextEntityId(int value) {
        nextId = value;
    }

    int entityCount() {
        return entities.size();
    }

    int pendingCount() {
        return pendingActors.size();
    }

    void stagePending(SceneEntity entity) {
        pendingActors.addLast(entity);
    }

    boolean conversationValid(
            SceneConversation definition, String node, int choice, ActorState source, int responder, int stamp) {
        return logic.conversationValid(definition, node, choice, source, responder, stamp);
    }

    boolean conversationStart(SceneConversation definition, ActorState source, int responder, int stamp) {
        return logic.conversationStart(definition, source, responder, stamp);
    }

    boolean conversationResponse(
            SceneConversation definition, String node, int choice, ActorState source, int responder, int stamp) {
        return logic.conversationResponse(definition, node, choice, source, responder, stamp);
    }

    boolean scriptedSpawn(SceneActions.Spawn actor, int stamp, String source, String activator) {
        return spawns.scripted(actor, stamp, source, activator);
    }

    public boolean walkable(float x, float y, int ignore) {
        return collisions.walkable(x, y, ignore);
    }
    /** Source ids whose static collision must be ignored because the entity is open or destroyed. */
    public java.util.Set<Integer> disabledCollisionSources() {
        return collisions.disabledSources();
    }

    public SceneCollision.Penetration penetration(float x, float y, int ignore) {
        return collisions.penetration(x, y, ignore);
    }

    @Override
    public boolean contact(float x, float y, int owner) {
        return collisions.contact(x, y, owner);
    }

    @Override
    public boolean attachable(int id) {
        return collisions.attachable(id);
    }

    @Override
    public int contactActor(float x, float y, float rotation, int owner, Object shape, int mask) {
        return collisions.contactActor(x, y, rotation, owner, shape, mask);
    }

    @Override
    public List<Integer> contactActors(float x, float y, float rotation, int owner, Object shape, int mask) {
        return collisions.contactActors(x, y, rotation, owner, shape, mask);
    }

    @Override
    public boolean activateMonster(
            List<FireCatalog.MonsterBand> bands, float x, float y, float rotation, int stamp, int owner) {
        return spawns.activateMonster(bands, x, y, rotation, stamp, owner);
    }

    @Override
    public boolean contact(float x, float y, float rotation, int owner, Object shape, int mask) {
        return collisions.contact(x, y, rotation, owner, shape, mask);
    }

    @Override
    public float reach(float x, float y, float rotation, Object shape, int mask, float length) {
        return collisions.reach(x, y, rotation, shape, mask, length);
    }
    /** Land one carried pot; pot behavior lives in PotSystem. */
    void potLand(SceneEntity entity, int stamp) {
        pots.land(entity, stamp);
    }
    /** Pot land damage uses the same prepared-region path as every scripted attack. */
    void damageRegion(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
        damage(region, x, y, rotation, stamp, owner, null);
    }
    /**
     * Native prop hazards: a placeable's own {@code HandlerConfig$Intersection} damage action.
     *
     * <p>The Gloaming Wildwoods brambles are {@code Dynamic/Hazards/Bramble thicket/*} props whose
     * handler damages whatever intersects the prop's shape, gated only by the handler's authored
     * refractory period. A prop is not an actor, so the deadline lives here rather than on an
     * entity, and the damage goes through the same prepared-region path a landed pot uses.
     */
    void hazardRegion(SceneContent.Entry hazard, List<ActorState> players, int stamp) {
        var region = hazard.spec().model("hazard-damage");
        var sensor = hazard.spec().model("sensor");
        if (region == null || sensor == null) return;
        int mask = hazard.spec().integer("sensor-mask", 0),
                pawnFlags = Math.round(content.stats().getOrDefault("player.collision-flags", 4f));
        if ((mask & pawnFlags) == 0) return;
        Object shape = sensor.arguments().get("value");
        int refractory = hazard.spec().integer("hazard-refractory", 0);
        var deadlines = hazardHits.computeIfAbsent(hazard.key(), key -> new LinkedHashMap<>());
        float c = (float) Math.cos(hazard.rotation()), s = (float) Math.sin(hazard.rotation());
        for (var player : players) {
            if (!activePlayer(player.id())) continue;
            if (!SceneClock.reached(stamp, deadlines.getOrDefault(player.id(), 0))) continue;
            float dx = player.x() - hazard.x(), dy = player.y() - hazard.y();
            if (!SceneShape.intersects(shape, dx * c + dy * s, -dx * s + dy * c, ScenePortals.PAWN_RADIUS)) continue;
            damage(region, hazard.x(), hazard.y(), hazard.rotation(), stamp, 0, shape);
            deadlines.put(player.id(), stamp + refractory);
        }
        deadlines.keySet().removeIf(id -> players.stream().noneMatch(player -> player.id() == id));
    }

    /** Spawn a native Bomb hazard patch for a pot variant. */
    SceneEntity hazard(
            String config,
            Object hazard,
            float radius,
            int lifetime,
            Map<String, String> arguments,
            float x,
            float y,
            float rotation,
            int stamp) {
        var fields = new TreeMap<String, String>();
        fields.put("config", config);
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Bomb");
        fields.put("shape", "Circle");
        fields.put("radius", Float.toString(radius));
        fields.put("collision-flags", hazard == null ? "16" : "0");
        fields.put("hazard-lifetime", Integer.toString(lifetime));
        fields.putAll(arguments);
        var spec = new SceneContent.Spec(fields);
        var binding = new SceneContent.Entry("hazard:" + nextId, x, y, rotation, spec);
        var entity = new SceneEntity(nextId++, stamp, binding, spec, null, content);
        entity.hazardStatus = hazard;
        insert(entity);
        return entity;
    }

    @Override
    public void damage(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
        damageSystem.damage(region, x, y, rotation, stamp, owner, null, null);
    }

    @Override
    public void damage(
            StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Object sourceShape) {
        damageSystem.damage(region, x, y, rotation, stamp, owner, sourceShape, null);
    }

    @Override
    public void sweep(
            StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner, Set<Integer> hit) {
        damageSystem.damage(region, x, y, rotation, stamp, owner, null, hit);
    }

    @Override
    public void damageTarget(StarterCatalog.Model region, int target, int stamp, int owner) {
        damageSystem.damageTarget(region, target, stamp, owner);
    }

    @Override
    public void sweep(
            StarterCatalog.Model region,
            float x,
            float y,
            float rotation,
            int stamp,
            int owner,
            Object shape,
            Set<Integer> hit) {
        damageSystem.damage(region, x, y, rotation, stamp, owner, shape, hit);
    }

    public void reviveImpulse(ActorState player, int stamp) {
        damageSystem.reviveImpulse(player, stamp);
    }

    @Override
    public void impulse(StarterCatalog.Model region, float x, float y, float rotation, int stamp, int owner) {
        damageSystem.impulse(region, x, y, rotation, stamp, owner);
    }

    @Override
    public boolean monsters(Object region, float x, float y, float rotation) {
        return damageSystem.monsters(region, x, y, rotation);
    }

    void advanceImpulse(SceneEntity e, int stamp) {
        movementSystem.advanceImpulse(e, stamp);
    }
}
