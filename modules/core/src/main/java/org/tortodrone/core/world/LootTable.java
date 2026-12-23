package org.tortodrone.core.world;

import java.util.*;
import java.util.random.RandomGenerator;

/**
 * One shared loot graph, resolved from the native spawn-table shapes exported into {@code
 * content/loot/}.
 *
 * <p>The engine never samples a loot table at export time: a resolved graph yields the awards the
 * native {@code TableSpawn} would spawn, and the caller creates the pickups. Only the entry shapes
 * the engine can express are accepted; a shape that needs data Phase 1 does not have (an item pool
 * selected by rarity, an {@code AutoItem} spawner, a themed tag set) is written as a
 * {@link Shape#REFUSED} node so validation reports it instead of silently dropping loot.
 */
public record LootTable(String name, LootTable.Node root) {
    public LootTable {
        if (name == null || !name.matches("[a-z][a-z0-9_]{0,63}"))
            throw new IllegalArgumentException("Invalid loot table name");
        Objects.requireNonNull(root);
    }

    /** The native entry shapes this engine resolves. */
    public enum Shape {
        /** {@code RandomEntry}: one weighted child. */
        WEIGHTED,
        /** {@code SimpleRandomEntry}: one equally likely child. */
        EQUAL,
        /** {@code CompoundEntry}: every child in order. */
        SEQUENCE,
        /** {@code OptionalEntry}: the child with the authored probability. */
        OPTIONAL,
        /** {@code FirstResultEntry}: the first child that yields an award. */
        FIRST,
        /** {@code DepthListEntry}: the band at the scene depth. */
        DEPTH,
        /** {@code TableEntry}: another shared table, once per count. */
        TABLE,
        /** {@code ItemEntry}: one item pickup. */
        ITEM,
        /** {@code ActorEntry} for a healing pickup: one heal for the actor's native amount. */
        HEAL,
        /** The crowns value ladder: crown item pickups drawn from the depth bands. */
        CROWNS,
        /** {@code ValueDepthListEntry} over heat: a heat pickup drawn from the depth bands. */
        HEAT,
        /** {@code ValueDepthListEntry} over hearts: health pickups drawn from the depth bands. */
        HEARTS,
        /** An authored empty leaf, e.g. a table branch a scene cannot satisfy. */
        NOTHING,
        /** A native shape this phase cannot express; keeps the native table name for the report. */
        REFUSED
    }

    /** One {@code ValueDepthEntry} band: an inclusive depth start and the interpolated bounds. */
    public record Band(int depth, float min, float max) {
        public Band {
            if (depth < 0 || depth > 1000 || !Float.isFinite(min) || !Float.isFinite(max))
                throw new IllegalArgumentException("Invalid loot value band");
        }
    }

    /** The depth bands of a {@code DepthListEntry}, plus the interpolation limits it applies. */
    public record DepthBand(int depth, Node then) {
        public DepthBand {
            if (depth < 0 || depth > 1000) throw new IllegalArgumentException("Invalid loot depth band");
            Objects.requireNonNull(then);
        }
    }

    /** One rung of a value ladder: the item spawned for that value. */
    public record ValueStep(int value, String item, String config) {
        public ValueStep {
            if (value <= 0 || value > 1_000_000) throw new IllegalArgumentException("Invalid loot value step");
            for (String text : List.of(item, config))
                if (text == null
                        || text.isBlank()
                        || text.length() > 256
                        || text.chars().anyMatch(c -> c < 32))
                    throw new IllegalArgumentException("Invalid loot value actor");
        }
    }

    /**
     * One node of a shared loot graph. Fields are meaningful per {@link Shape}; unused fields stay
     * empty so a malformed node can be refused instead of half-applied.
     */
    public record Node(
            Shape shape,
            List<Node> children,
            List<Float> weights,
            float chance,
            List<DepthBand> bands,
            List<Band> values,
            float bottom,
            float top,
            String table,
            int count,
            String item,
            String config,
            int heal,
            float mean,
            float dev,
            int offset,
            boolean difficulty,
            List<ValueStep> steps,
            String detail) {
        public Node {
            Objects.requireNonNull(shape);
            children = children == null ? List.of() : List.copyOf(children);
            weights = weights == null ? List.of() : List.copyOf(weights);
            bands = bands == null ? List.of() : List.copyOf(bands);
            values = values == null ? List.of() : List.copyOf(values);
            table = table == null ? "" : table;
            item = item == null ? "" : item;
            config = config == null ? "" : config;
            steps = steps == null ? List.of() : List.copyOf(steps);
            detail = detail == null ? "" : detail;
            if (children.size() > 256 || bands.size() > 64 || values.size() > 64 || steps.size() > 64)
                throw new IllegalArgumentException("Loot node is too large");
            if (weights.size() != 0 && weights.size() != children.size())
                throw new IllegalArgumentException("Loot weights do not match the children");
            for (float weight : weights)
                if (!Float.isFinite(weight) || weight < 0) throw new IllegalArgumentException("Invalid loot weight");
            if (!Float.isFinite(chance) || chance < 0 || chance > 1)
                throw new IllegalArgumentException("Invalid loot chance");
            if (count < 0 || count > 64) throw new IllegalArgumentException("Invalid loot repeat count");
            if (heal < 0 || heal > 1_000_000) throw new IllegalArgumentException("Invalid loot heal amount");
            switch (shape) {
                case WEIGHTED -> require(weights.size() > 0 && total(weights) > 0, "weighted loot needs weights");
                case EQUAL, SEQUENCE, FIRST -> require(!children.isEmpty(), "compound loot needs children");
                case OPTIONAL -> require(children.size() == 1, "optional loot needs one child");
                case DEPTH -> require(!bands.isEmpty(), "depth loot needs bands");
                case TABLE -> {
                    require(!table.isBlank() && count >= 1, "table loot needs a table and a count");
                    require(children.isEmpty(), "table loot has children");
                }
                case ITEM -> require(!item.isBlank() && !config.isBlank(), "item loot needs an item and a config");
                case HEAL -> require(!config.isBlank() && heal > 0, "heal loot needs a config and an amount");
                case CROWNS, HEAT, HEARTS ->
                    require(!steps.isEmpty() && !values.isEmpty(), "value loot needs a ladder and bands");
                case NOTHING, REFUSED -> require(children.isEmpty(), "empty loot has children");
            }
            if (shape == Shape.REFUSED && detail.isBlank())
                throw new IllegalArgumentException("Refused loot must state the native table");
        }

        private static void require(boolean condition, String message) {
            if (!condition) throw new IllegalArgumentException(message);
        }

        private static float total(List<Float> weights) {
            float sum = 0;
            for (float weight : weights) sum += weight;
            return sum;
        }

        public static Node weighted(List<Node> children, List<Float> weights) {
            return new Node(
                    Shape.WEIGHTED, children, weights, 0, null, null, 0, 0, "", 0, "", "", 0, 0, 0, 0, false, null, "");
        }

        public static Node of(Shape shape, List<Node> children) {
            return new Node(shape, children, null, 0, null, null, 0, 0, "", 0, "", "", 0, 0, 0, 0, false, null, "");
        }

        public static Node optional(float chance, Node child) {
            return new Node(
                    Shape.OPTIONAL,
                    List.of(child),
                    null,
                    chance,
                    null,
                    null,
                    0,
                    0,
                    "",
                    0,
                    "",
                    "",
                    0,
                    0,
                    0,
                    0,
                    false,
                    null,
                    "");
        }

        public static Node depth(List<DepthBand> bands, float bottom, float top) {
            return new Node(
                    Shape.DEPTH, null, null, 0, bands, null, bottom, top, "", 0, "", "", 0, 0, 0, 0, false, null, "");
        }

        public static Node table(String name, int count) {
            return new Node(
                    Shape.TABLE, null, null, 0, null, null, 0, 0, name, count, "", "", 0, 0, 0, 0, false, null, "");
        }

        public static Node item(String item, String config) {
            return new Node(
                    Shape.ITEM, null, null, 0, null, null, 0, 0, "", 0, item, config, 0, 0, 0, 0, false, null, "");
        }

        public static Node heal(String config, int amount) {
            return new Node(
                    Shape.HEAL, null, null, 0, null, null, 0, 0, "", 0, "", config, amount, 0, 0, 0, false, null, "");
        }

        public static Node value(
                Shape shape,
                List<Band> values,
                float mean,
                float dev,
                int offset,
                boolean difficulty,
                List<ValueStep> steps) {
            return new Node(
                    shape,
                    null,
                    null,
                    0,
                    null,
                    values,
                    0,
                    0,
                    "",
                    0,
                    "",
                    "",
                    0,
                    mean,
                    dev,
                    offset,
                    difficulty,
                    steps,
                    "");
        }

        public static Node empty(Shape shape) {
            return new Node(shape, null, null, 0, null, null, 0, 0, "", 0, "", "", 0, 0, 0, 0, false, null, "");
        }

        public static Node refused(String detail) {
            return new Node(
                    Shape.REFUSED, null, null, 0, null, null, 0, 0, "", 0, "", "", 0, 0, 0, 0, false, null, detail);
        }

        private static void plain(String text, String what) {
            if (text == null
                    || text.isBlank()
                    || text.length() > 256
                    || text.chars().anyMatch(c -> c < 32)) throw new IllegalArgumentException("Invalid " + what);
        }
    }

    /** One award a resolved graph would spawn; the caller creates the pickup entity. */
    public record Award(String config, String item, int heat, int heal) {
        public Award {
            if (config == null || config.isBlank() || config.length() > 256)
                throw new IllegalArgumentException("Invalid loot award config");
            item = item == null ? "" : item;
            if (heat < 0 || heal < 0 || heat > 1_000_000 || heal > 1_000_000)
                throw new IllegalArgumentException("Invalid loot award amount");
            int kinds = (item.isEmpty() ? 0 : 1) + (heat > 0 ? 1 : 0) + (heal > 0 ? 1 : 0);
            if (kinds != 1) throw new IllegalArgumentException("Loot award needs exactly one payment");
        }

        public static Award item(String config, String item) {
            return new Award(config, item, 0, 0);
        }

        public static Award heat(String config, int amount) {
            return new Award(config, "", amount, 0);
        }

        public static Award heal(String config, int amount) {
            return new Award(config, "", 0, amount);
        }

        public boolean isItem() {
            return !item.isEmpty();
        }

        public boolean isHeat() {
            return heat > 0;
        }

        public boolean isHeal() {
            return heal > 0;
        }
    }

    /** Resolution input: the scene depth, the tables this catalogue can reference, and the native
     *  difficulty reward scale that {@code modifyForDifficulty} value ladders apply. */
    public record Context(
            int depth,
            RandomGenerator random,
            java.util.function.Function<String, LootTable> tables,
            float rewardScale) {
        public Context {
            if (depth < 0 || depth > 1000) throw new IllegalArgumentException("Invalid scene depth");
            if (!Float.isFinite(rewardScale) || rewardScale <= 0)
                throw new IllegalArgumentException("Invalid loot reward scale");
            Objects.requireNonNull(random);
            Objects.requireNonNull(tables);
        }
    }

    /** The native {@code DungeonCodes.Difficulty.rewardScale} by wire ordinal: Easy, Medium, Hard.
     *  The stock client defaults to Easy, so an unselected mission pays 80% of the authored bounds. */
    public static float rewardScale(int difficulty) {
        return switch (difficulty) {
            case 0 -> .8f;
            case 2 -> 1.25f;
            default -> 1f;
        };
    }

    private static float total(List<Float> weights) {
        float sum = 0;
        for (float weight : weights) sum += weight;
        return sum;
    }

    /** Every award this graph yields at the context's depth. */
    public List<Award> resolve(Context context) {
        var awards = new ArrayList<Award>();
        resolve(root, context, awards, 0);
        return List.copyOf(awards);
    }

    private static void resolve(Node node, Context context, List<Award> awards, int depth) {
        if (depth > 64) throw new IllegalStateException("Loot graph nesting exceeds the limit");
        switch (node.shape()) {
            case WEIGHTED -> {
                double pick = context.random().nextDouble() * total(node.weights());
                for (int i = 0; i < node.weights().size(); i++) {
                    pick -= node.weights().get(i);
                    if (pick < 0) {
                        resolve(node.children().get(i), context, awards, depth + 1);
                        return;
                    }
                }
                resolve(node.children().getLast(), context, awards, depth + 1);
            }
            case EQUAL ->
                resolve(
                        node.children()
                                .get(context.random().nextInt(node.children().size())),
                        context,
                        awards,
                        depth + 1);
            case SEQUENCE -> {
                for (Node child : node.children()) resolve(child, context, awards, depth + 1);
            }
            case OPTIONAL -> {
                if (context.random().nextDouble() < node.chance())
                    resolve(node.children().getFirst(), context, awards, depth + 1);
            }
            case FIRST -> {
                for (Node child : node.children()) {
                    var trial = new ArrayList<Award>();
                    resolve(child, context, trial, depth + 1);
                    if (!trial.isEmpty()) {
                        awards.addAll(trial);
                        return;
                    }
                }
            }
            case DEPTH -> {
                int index = 0;
                for (int i = 0; i < node.bands().size(); i++)
                    if (node.bands().get(i).depth() <= context.depth()) index = i;
                resolve(node.bands().get(index).then(), context, awards, depth + 1);
            }
            case TABLE -> {
                LootTable table = context.tables().apply(node.table());
                if (table == null) throw new IllegalStateException("Missing shared loot table: " + node.table());
                for (int i = 0; i < node.count(); i++) resolve(table.root(), context, awards, depth + 1);
            }
            case ITEM -> awards.add(Award.item(node.config(), node.item()));
            case HEAL -> awards.add(Award.heal(node.config(), node.heal()));
            case CROWNS -> {
                int remaining = Math.max(0, value(node, context));
                for (int i = node.steps().size() - 1; i >= 0 && remaining > 0; i--)
                    while (remaining >= node.steps().get(i).value()) {
                        remaining -= node.steps().get(i).value();
                        awards.add(Award.item(
                                node.steps().get(i).config(),
                                node.steps().get(i).item()));
                    }
            }
            case HEAT -> {
                // The heat ladder spends its largest ember first, exactly like the crown ladder.
                int remaining = Math.max(0, value(node, context));
                for (int i = node.steps().size() - 1; i >= 0 && remaining > 0; i--)
                    while (remaining >= node.steps().get(i).value()) {
                        remaining -= node.steps().get(i).value();
                        awards.add(Award.heat(
                                node.steps().get(i).config(),
                                node.steps().get(i).value()));
                    }
            }
            case HEARTS -> {
                int value = Math.max(0, value(node, context));
                int remaining = value;
                for (int i = node.steps().size() - 1; i >= 0 && remaining > 0; i--) {
                    while (remaining >= node.steps().get(i).value()) {
                        remaining -= node.steps().get(i).value();
                        awards.add(Award.heal(
                                node.steps().get(i).config(),
                                node.steps().get(i).value()));
                    }
                }
            }
            case NOTHING -> {}
            case REFUSED -> {}
        }
    }
    /** {@code ValueDepthListEntry.b}: interpolate the band bounds toward the next band, scale each
     *  bound by the native difficulty reward scale when the table opts in, draw a gaussian at the
     *  authored mean/dev of the spread, clamp with the native truncating cast, then apply the value
     *  offset. */
    private static int value(Node node, Context context) {
        var bands = node.values();
        float min = 0, max = 0;
        for (int i = bands.size() - 1; i >= 0; i--) {
            if (bands.get(i).depth() > context.depth()) continue;
            min = bands.get(i).min();
            max = bands.get(i).max();
            if (i + 1 >= bands.size() || context.depth() == bands.get(i).depth()) break;
            float portion = (float) (context.depth() - bands.get(i).depth())
                    / (bands.get(i + 1).depth() - bands.get(i).depth());
            min += portion * (bands.get(i + 1).min() - min);
            max += portion * (bands.get(i + 1).max() - max);
            break;
        }
        if (node.difficulty()) {
            min *= context.rewardScale();
            max *= context.rewardScale();
        }
        float spread = max - min;
        int value = Math.round((float) context.random().nextGaussian(spread * node.mean() + min, spread * node.dev()));
        value = Math.max((int) min, Math.min((int) max, value));
        return value + node.offset();
    }

    /** Every refused native shape this graph reaches, for validation and the import report. */
    public List<String> refusals() {
        var refusals = new TreeSet<String>();
        refusals(root, refusals, 0);
        return List.copyOf(refusals);
    }

    private void refusals(Node node, Set<String> refusals, int depth) {
        if (depth > 64) return;
        if (node.shape() == Shape.REFUSED) refusals.add(node.detail());
        for (Node child : node.children()) refusals(child, refusals, depth + 1);
        for (DepthBand band : node.bands()) refusals(band.then(), refusals, depth + 1);
    }
}
