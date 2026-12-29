package org.tortodrone.core.world;

import java.io.IOException;
import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.StarterCatalog;

/** Allowlisted scene handlers. Owned and advanced by one SceneEntities simulation, never a timer. */
public final class SceneActions {
    public sealed interface Action
            permits Signal,
                    SourceSignal,
                    Failure,
                    Targeted,
                    DefaultEntrance,
                    NearestSignal,
                    Destroy,
                    DestroySource,
                    DestroyMany,
                    Spawn,
                    TableSpawn,
                    PawnStatus,
                    Conversation,
                    ClearDialog,
                    SetVariable,
                    VariableCondition,
                    Timer,
                    SourceEffect,
                    ActorChat,
                    GameplayEffect,
                    Impulse,
                    ProgressEvent,
                    NextFloor,
                    Memory,
                    Objective,
                    Delay,
                    Sequence,
                    Limited,
                    Count,
                    Choice,
                    ConversationJump,
                    CompleteMission {}

    public record SourceSignal(String name) implements Action {
        public SourceSignal {
            text(name);
        }
    }
    /** A natively resolved empty WarpActor location fails without moving anything. */
    public record Failure() implements Action {}

    public record Targeted(LogicTarget target, Action action) implements Action {
        public Targeted {
            Objects.requireNonNull(target);
            Objects.requireNonNull(action);
        }
    }

    public record DefaultEntrance(LogicTarget target) implements Action {
        public DefaultEntrance {
            Objects.requireNonNull(target);
        }
    }

    @FunctionalInterface
    public interface TargetResolution {
        List<String> resolve(LogicTarget target, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface SourceSignals {
        boolean signal(String name, int stamp, String source);
    }

    @FunctionalInterface
    public interface Entrances {
        boolean set(LogicTarget target, int stamp, String source, String activator);
    }

    public void targets(TargetResolution sink) {
        runner.targets(sink);
    }

    public void sourceSignals(SourceSignals sink) {
        runner.sourceSignals(sink);
    }

    public void entrances(Entrances sink) {
        runner.entrances(sink);
    }

    public record DestroySource() implements Action {}

    @FunctionalInterface
    public interface SourceDestruction {
        boolean destroy(int stamp, String source);
    }

    public void sourceDestruction(SourceDestruction sink) {
        runner.sourceDestruction(sink);
    }
    /** Native logic variables belong to Source, Activator or resolved Tagged logics, never a client object. */
    public record LogicTarget(String mode, String tag) {
        public LogicTarget {
            if (!Set.of("source", "activator", "tagged").contains(mode)
                    || tag == null
                    || mode.equals("tagged") == tag.isEmpty())
                throw new IllegalArgumentException("Invalid logic target");
            if (!tag.isEmpty()) text(tag);
        }
    }

    public record SetVariable(String name, boolean value, LogicTarget target) implements Action {
        public SetVariable {
            text(name);
            Objects.requireNonNull(target);
        }
    }
    /** Evaluate(Reference), with native missing-reference=false behavior. */
    public record VariableCondition(String name, LogicTarget target, Action action, Action otherwise)
            implements Action {
        public VariableCondition {
            text(name);
            Objects.requireNonNull(target);
            Objects.requireNonNull(action);
            Objects.requireNonNull(otherwise);
        }
    }

    public record Timer(int interval, int offset, int limit, Action action) implements Action {
        public Timer {
            if (interval < 1
                    || interval > 3_600_000
                    || offset < -3_600_000
                    || offset > 3_600_000
                    || limit < 0
                    || limit > 1_000_000) throw new IllegalArgumentException("Invalid scene timer");
            Objects.requireNonNull(action);
        }
    }

    public record ClearDialog(boolean activatorOnly) implements Action {}

    @FunctionalInterface
    public interface Variables {
        boolean set(SetVariable operation, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface VariableReads {
        boolean get(String name, LogicTarget target, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface DialogClears {
        boolean clear(boolean activatorOnly, int stamp, String source, String activator);
    }

    public void variables(Variables writes, VariableReads reads) {
        runner.variables(writes, reads);
    }

    public void dialogClears(DialogClears sink) {
        runner.dialogClears(sink);
    }

    public void conversationJumps(ConversationJumps sink) {
        runner.conversationJumps(sink);
    }

    public void missionCompletions(MissionCompletions sink) {
        runner.missionCompletions(sink);
    }
    /**
     * Native {@code DungeonActionConfig$ActorChat}: the speech bubble one actor shows.
     *
     * <p>The installed client renders a bubble only from a
     * {@code com.threerings.projectx.dungeon.data.effect.ActorChatEffect} whose target is the
     * speaking actor's {@code EntityKey}. The action names the effect config the native
     * definition pairs it with ({@code Feedback/Actor Chat}), the message-bundle keys the
     * config authors, and the balloon style, so nothing about the bubble is decided here.
     */
    public record ActorChat(
            StarterCatalog.Model config,
            String bundle,
            String style,
            String speaker,
            String message,
            LogicTarget target)
            implements Action {
        public ActorChat {
            Objects.requireNonNull(config);
            text(config.name());
            text(bundle);
            text(message);
            Objects.requireNonNull(style);
            Objects.requireNonNull(speaker);
            Objects.requireNonNull(target);
            if (SceneEffect.Chat.style(style) < 0)
                throw new IllegalArgumentException("Unsupported native balloon style: " + style);
            if (speaker.length() > 256 || bundle.length() > 256 || message.length() > 1024)
                throw new IllegalArgumentException("Native actor chat is too long");
        }
    }

    @FunctionalInterface
    public interface Chats {
        boolean apply(ActorChat chat, int stamp, String source, String activator);
    }

    public void chats(Chats sink) {
        runner.chats(sink);
    }

    /** A native effect's server action has a distinct, frozen source logic at its fire location. */
    public record GameplayEffect(StarterCatalog.Model config, Action action, String locationTag) implements Action {
        public GameplayEffect {
            Objects.requireNonNull(config);
            text(config.name());
            Objects.requireNonNull(action);
            Objects.requireNonNull(locationTag);
            if (!locationTag.isEmpty()) text(locationTag);
        }
    }

    public record Impulse(StarterCatalog.Model config) implements Action {
        public Impulse {
            Objects.requireNonNull(config);
            if (!config.name().equals("ImpartImpulse")
                    || !config.arguments()
                            .keySet()
                            .equals(Set.of("region", "impulse", "impulse-origin", "flags", "shape"))
                    || !(config.arguments().get("region") instanceof FireCatalog.DataValue region)
                    || !region.type().equals(org.tortodrone.core.WireTypes.REGION_DEFAULT)
                    || !(config.arguments().get("shape") instanceof FireCatalog.DataValue shape)
                    || !shape.type().equals("com.threerings.tudey.shape.config.ShapeConfig$Point")
                    || !(config.arguments().get("flags") instanceof Number flags)
                    || flags.doubleValue() != flags.intValue()
                    || flags.intValue() < 0
                    || flags.intValue() > 65535
                    || !(config.arguments().get("impulse") instanceof FireCatalog.DataValue impulse)
                    || !impulse.type().equals("com.threerings.projectx.dungeon.config.ImpulseConfig$DamageImpulse"))
                throw new IllegalArgumentException("Unsupported scripted point impulse");
            vector(SceneDamage.field(impulse, "translation"));
            vector(config.arguments().get("impulse-origin"));
            bounded(impulse, "duration", 3_600_000, true);
            bounded(impulse, "level", 1_000_000, true);
            bounded(region, "expansion", 1_000_000, false);
        }

        private static void vector(Object value) {
            if (!(value instanceof FireCatalog.DataValue data)
                    || !data.type().equals(org.tortodrone.core.WireTypes.VECTOR2F))
                throw new IllegalArgumentException("Invalid impulse vector");
            for (String axis : List.of("x", "y"))
                if (!(SceneDamage.field(data, axis) instanceof Number n)
                        || !Double.isFinite(n.doubleValue())
                        || Math.abs(n.doubleValue()) > 1_000_000)
                    throw new IllegalArgumentException("Invalid impulse vector component");
        }

        private static void bounded(Object data, String field, int limit, boolean integral) {
            if (!(SceneDamage.field(data, field) instanceof Number n)
                    || !Double.isFinite(n.doubleValue())
                    || n.doubleValue() < 0
                    || n.doubleValue() > limit
                    || integral && n.doubleValue() != n.longValue())
                throw new IllegalArgumentException("Invalid impulse " + field);
        }
    }

    @FunctionalInterface
    public interface GameplayEffects {
        boolean apply(GameplayEffect effect, int stamp, String source);
    }

    @FunctionalInterface
    public interface Impulses {
        boolean apply(Impulse impulse, int stamp, String source);
    }

    public void gameplayEffects(GameplayEffects sink) {
        runner.gameplayEffects(sink);
    }

    public void impulses(Impulses sink) {
        runner.impulses(sink);
    }

    public record NearestSignal(String tag, String name, int count, boolean excludeSource) implements Action {
        public NearestSignal {
            text(tag);
            text(name);
            if (count < 0 || count > 256) throw new IllegalArgumentException("Invalid signal subset size");
        }
    }

    @FunctionalInterface
    public interface NearestSignals {
        boolean apply(NearestSignal signal, int stamp, String source);
    }

    public void nearestSignals(NearestSignals sink) {
        runner.nearestSignals(sink);
    }

    public record Objective(org.tortodrone.core.character.KnightObjective mutation) implements Action {
        public Objective {
            Objects.requireNonNull(mutation);
        }
    }

    @FunctionalInterface
    public interface Objectives {
        boolean apply(
                org.tortodrone.core.character.KnightObjective operation, int stamp, String source, String activator);
    }

    public void objectives(Objectives sink) {
        runner.objectives(sink);
    }

    public void tableSpawns(TableSpawns sink) {
        runner.tableSpawns(sink);
    }

    public record Choice(List<Action> actions, List<Float> weights) implements Action {
        public Choice {
            actions = List.copyOf(actions);
            weights = List.copyOf(weights);
            if (actions.isEmpty() || actions.size() > 256 || actions.size() != weights.size())
                throw new IllegalArgumentException("Invalid weighted scene choice");
            double total = 0;
            for (float weight : weights) {
                if (!Float.isFinite(weight) || weight < 0) throw new IllegalArgumentException("Invalid scene weight");
                total += weight;
            }
            if (total <= 0) throw new IllegalArgumentException("Empty scene choice weight");
        }
    }
    /** The native KNIGHT memory target is its living Activator, never a client-selected knight. */
    public record Memory(org.tortodrone.core.character.KnightMemory mutation) implements Action {
        public Memory {
            Objects.requireNonNull(mutation);
        }
    }
    /** Native PartyBase target Activator; routing and settlement belong to its server-owned party. */
    public record NextFloor() implements Action {}

    public record Signal(String tag, String name) implements Action {
        public Signal {
            text(tag);
            text(name);
        }
    }

    public record Destroy(String tag) implements Action {
        public Destroy {
            text(tag);
        }
    }
    /** Compound native targets retain order/multiplicity and succeed if any actor was found. */
    public record DestroyMany(List<String> tags) implements Action {
        public DestroyMany {
            tags = List.copyOf(tags);
            if (tags.size() > 256) throw new IllegalArgumentException("Too many destruction targets");
            tags.forEach(SceneActions::text);
        }
    }
    /** Prepared Monster, cosmetic Block or sourced destroy-on-hit Block at an authored location. */
    public record Spawn(Map<String, String> fields, boolean activate, String locationTag, boolean activatorLocation)
            implements Action {
        public Spawn(Map<String, String> fields, boolean activate, String locationTag) {
            this(fields, activate, locationTag, false);
        }

        public Spawn(Map<String, String> fields, boolean activate) {
            this(fields, activate, "");
        }

        public Spawn(Map<String, String> fields) {
            this(fields, false);
        }

        public Spawn {
            Objects.requireNonNull(locationTag);
            if (!locationTag.isEmpty()) text(locationTag);
            if (activatorLocation && !locationTag.isEmpty())
                throw new IllegalArgumentException("Conflicting scene spawn locations");
            fields = Map.copyOf(fields);
            boolean monster = "com.threerings.projectx.dungeon.data.actor.Monster".equals(fields.get("native-type"))
                    && "Monster".equals(fields.get("kind"));
            boolean block = "com.threerings.projectx.dungeon.data.actor.Block".equals(fields.get("native-type"))
                    && "Block".equals(fields.get("kind"))
                    && !activate;
            boolean cosmetic = block && "Global".equals(fields.get("shape"));
            boolean breakable = block && "destroy".equals(fields.get("damage-action"));
            boolean platform = "com.threerings.projectx.dungeon.data.actor.Switch".equals(fields.get("native-type"))
                    && "Switch".equals(fields.get("kind"))
                    && "party".equals(fields.get("switch-mode"))
                    && !activate;
            var spec = new SceneContent.Spec(fields);
            boolean heat = "com.threerings.projectx.dungeon.data.actor.Pickup".equals(fields.get("native-type"))
                    && "Pickup".equals(fields.get("kind"))
                    && !activate
                    && spec.integer("pickup-heat", 0) > 0;
            if (fields.size() > 1024
                    || !(monster || cosmetic || breakable || platform || heat)
                    || fields.getOrDefault("config", "").isBlank())
                throw new IllegalArgumentException("Unsupported scene spawn actor");
            for (var field : fields.entrySet())
                if (field.getKey().endsWith(".chain-unsupported")
                        || field.getKey().length() > 256
                        || field.getValue().length() > 262144)
                    throw new IllegalArgumentException("Unsupported or oversized spawn metadata");
            if (heat) {
                if (spec.integer("pickup-heat", 0) > 1_000_000
                        || !spec.text("pickup-item", "").isEmpty()
                        || fields.containsKey("pickup-equip-slot")
                        || spec.integer("collision-flags", 0) != 16
                        || spec.integer("collision-mask", 0) != 3
                        || spec.integer("lifespan", 0) < 0
                        || spec.integer("lifespan", 0) > 3_600_000)
                    throw new IllegalArgumentException("Invalid scene heat pickup");
                for (String key : List.of("vacuum-speed", "vacuum-expansion"))
                    if (!Float.isFinite(spec.number(key, 0)) || spec.number(key, 0) < 0 || spec.number(key, 0) > 4096)
                        throw new IllegalArgumentException("Invalid scene pickup vacuum");
            }
            if (platform) ScenePartyPlatform.read(spec);
            var script = SceneMovementScript.read(spec);
            var program = SceneScript.read(spec);
            var targeting = SceneTargeting.read(spec);
            var wander = SceneWander.read(spec);
            var follow = SceneFollow.read(spec);
            if (follow != null
                    && (!monster
                            || targeting == null
                            || targeting.monsterMask() == 0
                            || script != null
                            || program != null
                            || wander != null)) throw new IllegalArgumentException("Conflicting native follow routine");
            if (!SceneAttackMotion.readAll(spec).isEmpty() && !monster)
                throw new IllegalArgumentException("Attack motion requires a monster actor");
            if ((targeting != null || wander != null) && (!monster || script != null || program != null))
                throw new IllegalArgumentException("Conflicting native targeting actor");
            if ((script != null || program != null) && !monster)
                throw new IllegalArgumentException("Movement script requires a monster actor");
            if (cosmetic
                    && (spec.integer("collision-flags", 0) != 0
                            || spec.integer("collision-mask", 0) != 0
                            || !spec.text("damage-action", "").isEmpty()))
                throw new IllegalArgumentException("Cosmetic scene block can collide or react to damage");
            for (String key : fields.keySet())
                if (key.endsWith(".chain-next")) {
                    int slot = spec.integer(key, -1),
                            rearm = spec.integer(key.substring(0, key.length() - 10) + "chain-rearm", -1);
                    if (slot < 0
                            || slot > 255
                            || !fields.containsKey("attack." + slot + ".clear")
                            || rearm < 0
                            || rearm > 3_600_000) throw new IllegalArgumentException("Invalid prepared attack chain");
                }
            for (String key : List.of(
                    "health",
                    "speed",
                    "radius",
                    "width",
                    "height",
                    "bounds-min-x",
                    "bounds-min-y",
                    "bounds-max-x",
                    "bounds-max-y"))
                if (!Float.isFinite(spec.number(key, 0)))
                    throw new IllegalArgumentException("Non-finite spawn actor value");
            if (monster
                            && (spec.number("health", 0) < 0
                                    || spec.number("health", 0) == 0 && script == null && program == null)
                    || spec.number("radius", 0) < 0
                    || spec.number("speed", 0) < 0) throw new IllegalArgumentException("Invalid spawn actor values");
            spec.config();
            int collision = spec.integer("collision-flags", 0);
            spec.integer("activate-time", 0);
            var model = spec.model("source-shape");
            if (collision != 0)
                SceneCollision.pawnShape(
                        spec, model == null ? null : model.arguments().get("value"));
        }
    }
    /** Analytics vocabulary only: no mapping to knight progress/completion flags is established. */
    public record ProgressEvent(String level, String progress) implements Action {
        public ProgressEvent {
            text(level);
            text(progress);
        }
    }
    /** Native InstanceOf(PawnLogic) status operations over this scene's entered knights. */
    public record PawnStatus(
            StarterCatalog.Model condition, FireCatalog.DataValue data, int clearMask, boolean activatorOnly)
            implements Action {
        public PawnStatus(StarterCatalog.Model condition, FireCatalog.DataValue data, int clearMask) {
            this(condition, data, clearMask, false);
        }

        public PawnStatus {
            if (condition == null) {
                if (data != null || clearMask < 0) throw new IllegalArgumentException("Invalid pawn status clear");
            } else {
                if (data == null
                        || clearMask != 0
                        || !data.type().equals("com.threerings.projectx.dungeon.config.StatusConditionConfig$Stop"))
                    throw new IllegalArgumentException("Unsupported scripted pawn status");
                float min = SceneDamage.number(data, "minDuration", 0),
                        max = SceneDamage.number(data, "maxDuration", 0);
                if (!Float.isFinite(min) || !Float.isFinite(max) || min < 0 || max < min || max > Integer.MAX_VALUE)
                    throw new IllegalArgumentException("Invalid scripted status duration");
            }
        }

        public boolean clear() {
            return condition == null;
        }
    }

    public record Conversation(String id, boolean activatorOnly) implements Action {
        public Conversation(String id) {
            this(id, false);
        }

        public Conversation {
            text(id);
        }
    }
    /** Native {@code ConversationJump}: replace the open dialog's node for the responding knight. */
    public record ConversationJump(String node) implements Action {
        public ConversationJump {
            text(node);
        }
    }
    /** Native {@code CompleteMission}: the response that runs it settles the named rank mission. */
    public record CompleteMission(String missionId) implements Action {
        public CompleteMission {
            text(missionId);
            if (missionId.length() > 128) throw new IllegalArgumentException("Invalid completed mission id");
        }
    }
    /** Cosmetic native effect at Source (empty tag) or authored Tagged locations. */
    public record SourceEffect(StarterCatalog.Model config, String locationTag) implements Action {
        public SourceEffect(StarterCatalog.Model config) {
            this(config, "");
        }

        public SourceEffect {
            Objects.requireNonNull(config);
            text(config.name());
            Objects.requireNonNull(locationTag);
            if (!locationTag.isEmpty()) text(locationTag);
        }
    }

    public record Delay(int millis, int variance, Action action) implements Action {
        public Delay(int millis, Action action) {
            this(millis, 0, action);
        }

        public Delay {
            if (millis < 0 || millis > 3_600_000 || variance < 0 || variance > 3_600_000)
                throw new IllegalArgumentException("Invalid scene action delay");
            Objects.requireNonNull(action);
        }
    }

    public record Sequence(List<Action> actions, boolean stopOnFailure) implements Action {
        public Sequence {
            actions = List.copyOf(actions);
            if (actions.size() > 256) throw new IllegalArgumentException("Too many compound actions");
        }
    }
    /** Native Conditional(Limit): each evaluation consumes one success, even if its action fails. */
    public record Limited(int limit, Action action, Action otherwise) implements Action {
        public Limited {
            if (limit < 0 || limit > 1_000_000) throw new IllegalArgumentException("Invalid condition limit");
            Objects.requireNonNull(action);
            Objects.requireNonNull(otherwise);
        }
    }
    /** Increment-only native counter followed by Equals(threshold). No reverse policy is implied. */
    public record Count(int threshold, Action action) implements Action {
        public Count {
            if (threshold < 1 || threshold > 1_000_000)
                throw new IllegalArgumentException("Invalid scene counter threshold");
            Objects.requireNonNull(action);
        }
    }

    public record Rule(
            String key,
            String event,
            String tag,
            String name,
            boolean all,
            Action action,
            String stateKey,
            String source,
            List<String> removedGroup) {
        public Rule(
                String key,
                String event,
                String tag,
                String name,
                boolean all,
                Action action,
                String stateKey,
                String source) {
            this(key, event, tag, name, all, action, stateKey, source, List.of());
        }

        public Rule(String key, String event, String tag, String name, boolean all, Action action) {
            this(key, event, tag, name, all, action, key, key);
        }

        public Rule {
            text(key);
            text(tag);
            text(stateKey);
            text(source);
            Objects.requireNonNull(action);
            if (!Set.of("removed", "signal", "signal-start", "signal-stop").contains(event))
                throw new IllegalArgumentException("Unsupported scene handler");
            if (!event.equals("removed")) text(name);
            removedGroup = List.copyOf(removedGroup);
            removedGroup.forEach(SceneActions::text);
            if (removedGroup.size() > 16
                    || new HashSet<>(removedGroup).size() != removedGroup.size()
                    || !removedGroup.isEmpty() && (!event.equals("removed") || !all || !removedGroup.contains(tag)))
                throw new IllegalArgumentException("Invalid actor-removal group");
        }
    }

    @FunctionalInterface
    public interface Conversations {
        boolean apply(Conversation operation, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface ConversationJumps {
        boolean apply(String node, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface MissionCompletions {
        boolean apply(String missionId, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface Effects {
        boolean apply(SourceEffect operation, int stamp, String source);
    }

    @FunctionalInterface
    public interface FloorAdvances {
        boolean apply(int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface Memories {
        boolean apply(org.tortodrone.core.character.KnightMemory operation, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface PawnStatuses {
        boolean apply(PawnStatus operation, int stamp, String source, String activator);
    }

    /** Native TableSpawn/TableSpawnPerMember over a shared content loot table. */
    public record TableSpawn(String table, boolean perMember) implements Action {
        public TableSpawn {
            if (table == null || !table.matches("[a-z][a-z0-9_]{0,63}"))
                throw new IllegalArgumentException("Invalid scene loot table");
        }
    }

    @FunctionalInterface
    public interface TableSpawns {
        boolean apply(TableSpawn spawn, int stamp, String source);
    }

    @FunctionalInterface
    public interface SpawnActors {
        boolean apply(Spawn actor, int stamp, String source);
    }

    @FunctionalInterface
    public interface SourcedSpawnActors {
        boolean apply(Spawn actor, int stamp, String source, String activator);
    }

    @FunctionalInterface
    public interface DestroyActors {
        boolean apply(String tag, int stamp, String source);
    }

    @FunctionalInterface
    public interface Signals {
        boolean apply(String tag, String name, int stamp);
    }

    @FunctionalInterface
    public interface SourcedSignals {
        boolean apply(String tag, String name, int stamp, String source);
    }

    private static SourcedSpawnActors sourced(SpawnActors spawn) {
        Objects.requireNonNull(spawn);
        return (actor, stamp, source, activator) -> spawn.apply(actor, stamp, source);
    }
    /** A native script step retains its action's condition counters across Goto loops. */
    public final class Prepared {
        private final SceneActionRunner.Node root;

        private Prepared(Action action) {
            root = new SceneActionRunner.Node(action);
        }

        private SceneActions owner() {
            return SceneActions.this;
        }
    }

    public Prepared prepare(Action action) {
        validate(action, 0, new int[] {0});
        return new Prepared(action);
    }

    public boolean perform(Prepared prepared, int stamp, String source, String activator) {
        text(source);
        text(activator);
        if (prepared.owner() != this) throw new IllegalArgumentException("Foreign scene action");
        return runner.perform(prepared.root, stamp, source, activator);
    }

    private final SceneActionRunner runner;

    public SceneActions(List<Rule> rules, Signals signals) {
        this(rules, adapt(signals));
    }

    private static SourcedSignals adapt(Signals signals) {
        Objects.requireNonNull(signals);
        return (tag, name, stamp, source) -> signals.apply(tag, name, stamp);
    }

    public SceneActions(List<Rule> rules, SourcedSignals signals) {
        this(rules, signals, new Random());
    }

    public SceneActions(List<Rule> rules, SourcedSignals signals, java.util.random.RandomGenerator random) {
        this(rules, signals, random, (tag, stamp, source) -> false);
    }

    public SceneActions(
            List<Rule> rules, SourcedSignals signals, java.util.random.RandomGenerator random, DestroyActors destroy) {
        this(rules, signals, random, destroy, (actor, stamp, source) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SpawnActors spawn) {
        this(rules, signals, random, destroy, spawn, (operation, stamp, source, activator) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SpawnActors spawn,
            PawnStatuses pawnStatuses) {
        this(rules, signals, random, destroy, spawn, pawnStatuses, (operation, stamp, source, activator) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SpawnActors spawn,
            PawnStatuses pawnStatuses,
            Conversations conversations) {
        this(rules, signals, random, destroy, spawn, pawnStatuses, conversations, (operation, stamp, source) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SpawnActors spawn,
            PawnStatuses pawnStatuses,
            Conversations conversations,
            Effects effects) {
        this(rules, signals, random, destroy, sourced(spawn), pawnStatuses, conversations, effects);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SourcedSpawnActors spawn,
            PawnStatuses pawnStatuses,
            Conversations conversations,
            Effects effects) {
        this(
                rules,
                signals,
                random,
                destroy,
                spawn,
                pawnStatuses,
                conversations,
                effects,
                (stamp, source, activator) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SourcedSpawnActors spawn,
            PawnStatuses pawnStatuses,
            Conversations conversations,
            Effects effects,
            FloorAdvances floorAdvances) {
        this(
                rules,
                signals,
                random,
                destroy,
                spawn,
                pawnStatuses,
                conversations,
                effects,
                floorAdvances,
                (operation, stamp, source, activator) -> false);
    }

    public SceneActions(
            List<Rule> rules,
            SourcedSignals signals,
            java.util.random.RandomGenerator random,
            DestroyActors destroy,
            SourcedSpawnActors spawn,
            PawnStatuses pawnStatuses,
            Conversations conversations,
            Effects effects,
            FloorAdvances floorAdvances,
            Memories memories) {
        runner = new SceneActionRunner(
                rules, signals, random, destroy, spawn, pawnStatuses, conversations, effects, floorAdvances, memories);
    }

    public void removed(Set<String> tags, java.util.function.Predicate<String> remaining, int stamp) {
        runner.removed(tags, remaining, stamp, "removed");
    }

    public void removed(Set<String> tags, java.util.function.Predicate<String> remaining, int stamp, String activator) {
        runner.removed(tags, remaining, stamp, activator);
    }

    public void signal(String tag, String name, int stamp) {
        runner.signal(tag, name, stamp);
    }

    public void signal(String tag, String name, int stamp, String source) {
        runner.signal(tag, name, stamp, source);
    }
    /** Native subset selection addresses a receiver logic, not every logic sharing its tag. */
    public void signalTo(String tag, String name, int stamp, String source, String receiver) {
        runner.signalTo(tag, name, stamp, source, receiver);
    }
    /** Signal(Source) addresses each of the receiver's handlers once, regardless of tag aliases. */
    public void signalSource(String receiver, String name, int stamp, String source) {
        runner.signalSource(receiver, name, stamp, source);
    }
    /** The triggering signal name while a signal handler action is executing, or empty. */
    public String activeSignal() {
        return runner.activeSignal();
    }
    /** Equal-time actions retain authored order; overdue work executes on the current scene tick. */
    public void advance(int stamp) {
        runner.advance(stamp);
    }
    /** Only server-authored conversation responses enqueue standalone graphs. */
    public boolean perform(Action action, int stamp, String source) {
        return perform(action, stamp, source, source);
    }

    public boolean perform(Action action, int stamp, String source, String activator) {
        text(source);
        text(activator);
        validate(action, 0, new int[] {0});
        return runner.perform(action, stamp, source, activator);
    }

    public int pending() {
        return runner.pending();
    }

    public void cancelSource(String source) {
        runner.cancelSource(source);
    }

    public static Set<String> conversationIds(Action action) {
        validate(action, 0, new int[] {0});
        var ids = new LinkedHashSet<String>();
        conversationIds(action, ids);
        return Set.copyOf(ids);
    }

    private static void conversationIds(Action action, Set<String> ids) {
        switch (action) {
            case Conversation conversation -> ids.add(conversation.id());
            case Delay delay -> conversationIds(delay.action(), ids);
            case GameplayEffect effect -> conversationIds(effect.action(), ids);
            case Sequence sequence -> {
                for (var child : sequence.actions()) conversationIds(child, ids);
            }
            case Choice choice -> {
                for (var child : choice.actions()) conversationIds(child, ids);
            }
            case Limited limited -> {
                conversationIds(limited.action(), ids);
                conversationIds(limited.otherwise(), ids);
            }
            case VariableCondition condition -> {
                conversationIds(condition.action(), ids);
                conversationIds(condition.otherwise(), ids);
            }
            case Timer timer -> conversationIds(timer.action(), ids);
            case Count counter -> conversationIds(counter.action(), ids);
            case Targeted targeted -> conversationIds(targeted.action(), ids);
            case Spawn spawn -> {
                try {
                    ids.addAll(SceneScript.conversations(new SceneContent.Spec(spawn.fields())));
                } catch (IOException invalid) {
                    throw new IllegalArgumentException("Invalid spawned actor dialogue", invalid);
                }
            }
            default -> {}
        }
    }

    public long rejected() {
        return runner.rejected();
    }

    public Set<String> workSources() {
        return runner.workSources();
    }

    /** Every node name a {@link ConversationJump} in the graph can reach. A dialog response
     *  that carries one must keep its panel open until the jump delivers the next node. */
    public static Set<String> jumps(Action action) {
        validate(action, 0, new int[] {0});
        var nodes = new LinkedHashSet<String>();
        collectJumps(action, nodes);
        return Set.copyOf(nodes);
    }

    private static void collectJumps(Action action, Set<String> nodes) {
        switch (action) {
            case ConversationJump jump -> nodes.add(jump.node());
            case Delay delay -> collectJumps(delay.action(), nodes);
            case GameplayEffect effect -> collectJumps(effect.action(), nodes);
            case Sequence sequence -> {
                for (var child : sequence.actions()) collectJumps(child, nodes);
            }
            case Choice choice -> {
                for (var child : choice.actions()) collectJumps(child, nodes);
            }
            case Limited limited -> {
                collectJumps(limited.action(), nodes);
                collectJumps(limited.otherwise(), nodes);
            }
            case VariableCondition condition -> {
                collectJumps(condition.action(), nodes);
                collectJumps(condition.otherwise(), nodes);
            }
            case Timer timer -> collectJumps(timer.action(), nodes);
            case Count counter -> collectJumps(counter.action(), nodes);
            case Targeted targeted -> collectJumps(targeted.action(), nodes);
            default -> {}
        }
    }

    /** The mission id a {@link CompleteMission} node in the graph settles, or null. */
    public static String completesMission(Action action) {
        if (action == null) return null;
        validate(action, 0, new int[] {0});
        var result = new String[] {null};
        collectCompletion(action, result);
        return result[0];
    }

    private static void collectCompletion(Action action, String[] result) {
        if (result[0] != null) return;
        switch (action) {
            case CompleteMission completion -> result[0] = completion.missionId();
            case Delay delay -> collectCompletion(delay.action(), result);
            case GameplayEffect effect -> collectCompletion(effect.action(), result);
            case Sequence sequence -> {
                for (var child : sequence.actions()) collectCompletion(child, result);
            }
            case Choice choice -> {
                for (var child : choice.actions()) collectCompletion(child, result);
            }
            case Limited limited -> {
                collectCompletion(limited.action(), result);
                collectCompletion(limited.otherwise(), result);
            }
            case VariableCondition condition -> {
                collectCompletion(condition.action(), result);
                collectCompletion(condition.otherwise(), result);
            }
            case Timer timer -> collectCompletion(timer.action(), result);
            case Count counter -> collectCompletion(counter.action(), result);
            case Targeted targeted -> collectCompletion(targeted.action(), result);
            default -> {}
        }
    }

    public void close() {
        runner.close();
    }

    static void text(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 256
                || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid scene action name");
    }

    static void validate(Action action, int depth, int[] count) {
        if (depth > 16 || ++count[0] > 1024) throw new IllegalArgumentException("Scene action graph exceeds limit");
        switch (action) {
            case Count counter -> validate(counter.action(), depth + 1, count);
            case Targeted targeted -> validate(targeted.action(), depth + 1, count);
            case Timer timer -> validate(timer.action(), depth + 1, count);
            case VariableCondition condition -> {
                validate(condition.action(), depth + 1, count);
                validate(condition.otherwise(), depth + 1, count);
            }
            case Delay delay -> validate(delay.action(), depth + 1, count);
            case GameplayEffect effect -> validate(effect.action(), depth + 1, count);
            case Sequence sequence -> {
                for (var child : sequence.actions()) validate(child, depth + 1, count);
            }
            case Choice choice -> {
                for (var child : choice.actions()) validate(child, depth + 1, count);
            }
            case Limited limited -> {
                validate(limited.action(), depth + 1, count);
                validate(limited.otherwise(), depth + 1, count);
            }
            default -> {}
        }
    }

    public static Action parse(String json) throws IOException {
        try {
            if (json.length() > 4_000_000) throw new IllegalArgumentException("Scene action metadata exceeds limit");
            var action = decode(Json.parse(json, 32, 1024, 262144), 0, new int[] {0});
            validate(action, 0, new int[] {0});
            return action;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            throw new IOException("Invalid scene action graph", invalid);
        }
    }

    private static Action decode(Object value, int depth, int[] count) throws IOException {
        if (depth > 16 || ++count[0] > 1024 || !(value instanceof Map<?, ?> map))
            throw new IllegalArgumentException("Invalid scene action graph");
        Object kind = map.get("kind");
        if ("count".equals(kind) && map.keySet().equals(Set.of("kind", "threshold", "action")))
            return new Count(integer(map.get("threshold")), decode(map.get("action"), depth + 1, count));
        if ("failure".equals(kind) && map.keySet().equals(Set.of("kind"))) return new Failure();
        if ("source-signal".equals(kind) && map.keySet().equals(Set.of("kind", "name")))
            return new SourceSignal(tag(map.get("name")));
        if ("default-entrance".equals(kind) && map.keySet().equals(Set.of("kind", "target")))
            return new DefaultEntrance(logicTarget(map.get("target")));
        if ("targeted".equals(kind) && map.keySet().equals(Set.of("kind", "target", "action")))
            return new Targeted(logicTarget(map.get("target")), decode(map.get("action"), depth + 1, count));
        if ("destroy-source".equals(kind) && map.keySet().equals(Set.of("kind"))) return new DestroySource();
        if ("clear-dialog".equals(kind)
                && map.keySet().equals(Set.of("kind", "activator"))
                && map.get("activator") instanceof Boolean only) return new ClearDialog(only);
        if ("set-variable".equals(kind)
                && map.keySet().equals(Set.of("kind", "name", "value", "target"))
                && map.get("value") instanceof Boolean bool)
            return new SetVariable(tag(map.get("name")), bool, logicTarget(map.get("target")));
        if ("variable-condition".equals(kind)
                && map.keySet().equals(Set.of("kind", "name", "target", "action", "otherwise")))
            return new VariableCondition(
                    tag(map.get("name")),
                    logicTarget(map.get("target")),
                    decode(map.get("action"), depth + 1, count),
                    decode(map.get("otherwise"), depth + 1, count));
        if ("timer".equals(kind) && map.keySet().equals(Set.of("kind", "interval", "offset", "limit", "action")))
            return new Timer(
                    integer(map.get("interval")),
                    integer(map.get("offset")),
                    integer(map.get("limit")),
                    decode(map.get("action"), depth + 1, count));
        if ("gameplay-effect".equals(kind) && map.keySet().equals(Set.of("kind", "config", "action", "tag")))
            return new GameplayEffect(
                    FireCatalog.modelJson(string(map.get("config"))),
                    decode(map.get("action"), depth + 1, count),
                    string(map.get("tag")));
        if ("actor-chat".equals(kind)
                && map.keySet().equals(Set.of("kind", "config", "bundle", "style", "speaker", "message", "target"))) {
            var model = FireCatalog.modelJson(string(map.get("config")));
            if (!model.name().equals("Feedback/Actor Chat")
                    || !model.arguments().isEmpty())
                throw new IllegalArgumentException("Unsupported native actor chat effect config");
            String speaker = string(map.get("speaker"));
            return new ActorChat(
                    model,
                    tag(map.get("bundle")),
                    string(map.get("style")),
                    speaker == null || speaker.isBlank() ? "" : tag(speaker),
                    tag(map.get("message")),
                    logicTarget(map.get("target")));
        }
        if ("source-impulse".equals(kind) && map.keySet().equals(Set.of("kind", "config")))
            return new Impulse(FireCatalog.modelJson(string(map.get("config"))));
        if ("nearest-signal".equals(kind)
                && map.keySet().equals(Set.of("kind", "tag", "name", "count", "excludeSource"))
                && map.get("count") instanceof Number number
                && map.get("excludeSource") instanceof Boolean exclude) {
            long size = number.longValue();
            if (number.doubleValue() != size) throw new IllegalArgumentException("Fractional target count");
            return new NearestSignal(tag(map.get("tag")), tag(map.get("name")), Math.toIntExact(size), exclude);
        }
        if ("weighted-choice".equals(kind)
                && map.keySet().equals(Set.of("kind", "actions", "weights"))
                && map.get("actions") instanceof List<?> actions
                && map.get("weights") instanceof List<?> weights) {
            var children = new ArrayList<Action>();
            var numbers = new ArrayList<Float>();
            for (var child : actions) children.add(decode(child, depth + 1, count));
            for (var weight : weights) {
                if (!(weight instanceof Number number)) throw new IllegalArgumentException("Invalid weight");
                numbers.add(number.floatValue());
            }
            return new Choice(children, numbers);
        }
        if ("next-floor".equals(kind) && map.keySet().equals(Set.of("kind"))) return new NextFloor();
        if ("knight-objective".equals(kind) && map.keySet().equals(Set.of("kind", "name", "text")))
            return new Objective(new org.tortodrone.core.character.KnightObjective(
                    string(map.get("name")), map.get("text") == null ? null : string(map.get("text"))));
        if ("knight-memory".equals(kind)
                && map.keySet().equals(Set.of("kind", "name", "remember"))
                && map.get("remember") instanceof Boolean remember)
            return new Memory(new org.tortodrone.core.character.KnightMemory(string(map.get("name")), remember));
        if ("progress-event".equals(kind) && map.keySet().equals(Set.of("kind", "level", "progress")))
            return new ProgressEvent(string(map.get("level")), string(map.get("progress")));
        if ("source-effect".equals(kind) && map.keySet().equals(Set.of("kind", "config")))
            return new SourceEffect(FireCatalog.modelJson(string(map.get("config"))));
        if ("tagged-effect".equals(kind) && map.keySet().equals(Set.of("kind", "config", "tag")))
            return new SourceEffect(FireCatalog.modelJson(string(map.get("config"))), tag(map.get("tag")));
        if ("conversation".equals(kind)
                && map.keySet().equals(Set.of("kind", "id", "activator"))
                && map.get("activator") instanceof Boolean target)
            return new Conversation(string(map.get("id")), target);
        if ("conversation-jump".equals(kind) && map.keySet().equals(Set.of("kind", "node")))
            return new ConversationJump(tag(map.get("node")));
        if ("complete-mission".equals(kind) && map.keySet().equals(Set.of("kind", "mission")))
            return new CompleteMission(tag(map.get("mission")));
        if ("pawn-status".equals(kind)
                && (map.keySet().equals(Set.of("kind", "config"))
                        || map.keySet().equals(Set.of("kind", "config", "activator"))
                                && Boolean.TRUE.equals(map.get("activator")))) {
            var model = FireCatalog.modelJson(string(map.get("config")));
            if (!(model.arguments().get("reference") instanceof StarterCatalog.Model reference)
                    || !(model.arguments().get("data") instanceof FireCatalog.DataValue data))
                throw new IllegalArgumentException("Incomplete scripted pawn status");
            return new PawnStatus(reference, data, 0, Boolean.TRUE.equals(map.get("activator")));
        }
        if ("pawn-clear".equals(kind)
                && (map.keySet().equals(Set.of("kind", "mask"))
                        || map.keySet().equals(Set.of("kind", "mask", "activator"))
                                && Boolean.TRUE.equals(map.get("activator")))
                && map.get("mask") instanceof Number mask) {
            if (mask.doubleValue() != mask.longValue()) throw new IllegalArgumentException("Invalid status mask");
            return new PawnStatus(
                    null, null, Math.toIntExact(mask.longValue()), Boolean.TRUE.equals(map.get("activator")));
        }
        if ("spawn".equals(kind)
                && (map.keySet().equals(Set.of("kind", "fields", "activate"))
                        || map.keySet().equals(Set.of("kind", "fields", "activate", "tag"))
                        || map.keySet().equals(Set.of("kind", "fields", "activate", "activator"))
                                && Boolean.TRUE.equals(map.get("activator")))
                && map.get("activate") instanceof Boolean activate
                && map.get("fields") instanceof Map<?, ?> raw) {
            var fields = new HashMap<String, String>();
            for (var entry : raw.entrySet()) fields.put(string(entry.getKey()), string(entry.getValue()));
            return new Spawn(
                    fields,
                    activate,
                    map.containsKey("tag") ? tag(map.get("tag")) : "",
                    Boolean.TRUE.equals(map.get("activator")));
        }
        if ("table-spawn".equals(kind)
                && map.keySet().equals(Set.of("kind", "table", "perMember"))
                && map.get("perMember") instanceof Boolean perMember)
            return new TableSpawn(string(map.get("table")), perMember);
        if ("destroy-many".equals(kind)
                && map.keySet().equals(Set.of("kind", "tags"))
                && map.get("tags") instanceof List<?> tags)
            return new DestroyMany(tags.stream().map(SceneActions::string).toList());
        if ("destroy".equals(kind) && map.keySet().equals(Set.of("kind", "tag")))
            return new Destroy(string(map.get("tag")));
        if ("signal".equals(kind) && map.keySet().equals(Set.of("kind", "tag", "name")))
            return new Signal(string(map.get("tag")), string(map.get("name")));
        if ("delay".equals(kind)
                && (map.keySet().equals(Set.of("kind", "millis", "action"))
                        || map.keySet().equals(Set.of("kind", "millis", "variance", "action")))
                && map.get("millis") instanceof Number number) {
            long millis = number.longValue();
            if (number.doubleValue() != millis) throw new IllegalArgumentException("Fractional delay");
            int variance = 0;
            if (map.containsKey("variance")) {
                if (!(map.get("variance") instanceof Number v) || v.doubleValue() != v.longValue())
                    throw new IllegalArgumentException("Invalid delay variance");
                variance = Math.toIntExact(((Number) map.get("variance")).longValue());
            }
            return new Delay(Math.toIntExact(millis), variance, decode(map.get("action"), depth + 1, count));
        }
        if ("sequence".equals(kind)
                && map.keySet().equals(Set.of("kind", "stopOnFailure", "actions"))
                && map.get("stopOnFailure") instanceof Boolean stop
                && map.get("actions") instanceof List<?> list) {
            var actions = new ArrayList<Action>();
            for (var child : list) actions.add(decode(child, depth + 1, count));
            return new Sequence(actions, stop);
        }
        if ("limited".equals(kind)
                && map.keySet().equals(Set.of("kind", "limit", "action", "otherwise"))
                && map.get("limit") instanceof Number number) {
            long limit = number.longValue();
            if (number.doubleValue() != limit) throw new IllegalArgumentException("Fractional condition limit");
            return new Limited(
                    Math.toIntExact(limit),
                    decode(map.get("action"), depth + 1, count),
                    decode(map.get("otherwise"), depth + 1, count));
        }
        throw new IllegalArgumentException("Unsupported scene action or fields");
    }

    private static String string(Object value) {
        if (!(value instanceof String text)) throw new IllegalArgumentException("Expected scene action text");
        return text;
    }

    private static int integer(Object value) {
        if (!(value instanceof Number n) || n.doubleValue() != n.longValue())
            throw new IllegalArgumentException("Expected scene action integer");
        return Math.toIntExact(n.longValue());
    }

    private static LogicTarget logicTarget(Object value) {
        if (!(value instanceof Map<?, ?> target) || !target.keySet().equals(Set.of("mode", "tag")))
            throw new IllegalArgumentException("Invalid logic target");
        return new LogicTarget(string(target.get("mode")), string(target.get("tag")));
    }

    private static String tag(Object value) {
        String result = string(value);
        text(result);
        return result;
    }

    public static Rule rule(SceneContent.Entry entry) throws IOException {
        var spec = entry.spec();
        if (!Set.of("true", "false").contains(spec.text("all", "false")))
            throw new IOException("Invalid actor-removal all flag");
        String key = entry.key() + ":" + spec.text("handler-index", "");
        String group = spec.text("removed-group", "");
        return new Rule(
                key,
                spec.text("event", ""),
                spec.text("watch-tag", ""),
                spec.text("signal", ""),
                spec.flag("all", false),
                parse(spec.text("action", "")),
                spec.text("state-key", key),
                "entry:" + entry.key(),
                group.isEmpty() ? List.of() : Arrays.asList(group.split(",", -1)));
    }
}
