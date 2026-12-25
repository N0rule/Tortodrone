package org.tortodrone.core.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.Yaml;

/**
 * Shared loot definitions from {@code content/loot/}: the monster sizes, the treasure blocks and
 * mineral nodes, and the crown/heat pickups they draw from.
 *
 * <p>A map carries no loot graph. A monster inherits its size from the catalogue, a block or
 * mineral node from its native config name, so a floor that places the same actor needs no import
 * change. {@code content/loot/minerals.yml} holds the mineral deposits and the native
 * {@code ItemDepthWeightConfig} ladder their rarity draw reads.
 */
public final class LootCatalog {
    private static final LootCatalog EMPTY = new LootCatalog(Map.of(), Map.of(), Set.of(), Map.of(), Map.of());

    private final Map<String, LootTable> tables;
    /** Native actor config name to the shared table a destroyed block runs. */
    private final Map<String, String> blocks;
    /** Native block configs whose destruction action is a per-member table spawn. */
    private final Set<String> perMemberBlocks;
    /** Native pickup actor config to its prepared pickup fields. */
    private final Map<String, Map<String, String>> pickups;
    /** Native mineral node config to the mineral it breaks into. */
    private final Map<String, Mineral> minerals;

    LootCatalog(
            Map<String, LootTable> tables,
            Map<String, String> blocks,
            Set<String> perMemberBlocks,
            Map<String, Map<String, String>> pickups,
            Map<String, Mineral> minerals) {
        this.tables = Map.copyOf(tables);
        this.blocks = Map.copyOf(blocks);
        this.perMemberBlocks = Set.copyOf(perMemberBlocks);
        this.pickups = Map.copyOf(pickups);
        this.minerals = Map.copyOf(minerals);
    }

    /** One depthWeight ladder entry: native {@code DepthWeight.fc}. */
    public record Weight(int start, int ideal, int weight) {
        public float at(int depth) {
            if (depth < start) return 0f;
            if (depth >= ideal) return weight;
            return (float) (weight - 1) * (depth - start) / (ideal - start) + 1f;
        }
    }

    /** One deposit a mineral node's rarity draw can select. */
    public record Deposit(int size, String config, String nameKey, int count) {}

    /** One mineral theme; deposits are the native rarity pool the node's Shutdown spawns. */
    public record Mineral(
            String key, String node, String color, String inventory, List<Deposit> deposits, List<Weight> weights) {
        public Mineral {
            deposits = List.copyOf(deposits);
            weights = List.copyOf(weights);
        }

        /** The native weighted-reservoir draw over rarity keys 1..4 at this floor depth. */
        public Deposit roll(int depth, java.util.random.RandomGenerator random) {
            double total = 0;
            var values = new double[deposits.size()];
            for (int index = 0; index < deposits.size(); index++) {
                int size = deposits.get(index).size();
                values[index] =
                        size >= 0 && size < weights.size() ? weights.get(size).at(depth) : 0;
                total += values[index];
            }
            if (total <= 0) return null;
            double pick = random.nextDouble() * total;
            for (int index = 0; index < values.length; index++) {
                pick -= values[index];
                if (pick < 0) return deposits.get(index);
            }
            return deposits.getLast();
        }
    }

    public static LootCatalog empty() {
        return EMPTY;
    }

    public Map<String, LootTable> tables() {
        return tables;
    }

    /** The native config name to shared block table mapping; the map carries only placements. */
    public Map<String, String> blocks() {
        return blocks;
    }

    /** Whether a destroyed block runs a {@code TableSpawnPerMember} instead of a shared spawn. */
    public boolean blockPerMember(String config) {
        return config != null && perMemberBlocks.contains(config);
    }

    public LootTable table(String name) {
        return name == null ? null : tables.get(name);
    }

    /** The prepared pickup fields for a native pickup actor config: its own row, else `default`. */
    public Map<String, String> pickup(String config) {
        if (config == null) return null;
        var profile = pickups.get(config);
        return profile != null ? profile : pickups.get("default");
    }

    public Map<String, Map<String, String>> pickups() {
        return pickups;
    }

    /** Every mineral theme, keyed by its native node config. */
    public Map<String, Mineral> minerals() {
        return minerals;
    }

    /** The mineral whose native node config this is, or null. */
    public Mineral mineralNode(String config) {
        return config == null ? null : minerals.get(config);
    }

    /** The shared table a destroyed block with this native config runs, or null. */
    public LootTable block(String config) {
        String name = config == null ? null : blocks.get(config);
        return name == null ? null : tables.get(name);
    }

    /** Every refusal the shared graphs carry, so validation reports them instead of hiding them. */
    public List<String> refusals() {
        var refusals = new TreeSet<String>();
        for (var table : tables.values()) refusals.addAll(table.refusals());
        return List.copyOf(refusals);
    }

    public static LootCatalog load(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return EMPTY;
        org.tortodrone.core.ContentFiles.safe(folder);
        var tables = new TreeMap<String, LootTable>();
        var blocks = new TreeMap<String, String>();
        var perMemberBlocks = new TreeSet<String>();
        var pickups = new TreeMap<String, Map<String, String>>();
        var minerals = new TreeMap<String, Mineral>();
        var weights = new TreeMap<String, List<LootTable.Band>>();
        var files = new ArrayList<Path>();
        try (var listed = Files.list(folder)) {
            listed.filter(path -> path.getFileName().toString().endsWith(".yml"))
                    .forEach(files::add);
        }
        files.sort(null);
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (name.equals("weights.yml")) {
                weights.putAll(weights(folder));
                continue;
            }
            if (name.equals("minerals.yml")) {
                loadMinerals(file, minerals);
                continue;
            }
            if (name.equals("pickups.yml")) {
                var root = Yaml.read(file);
                Yaml.fields(root, file.toString(), "format", "pickups");
                if (!"1".equals(String.valueOf(root.get("format"))))
                    throw new IOException(file + ": unsupported loot pickup format");
                for (var entry :
                        Yaml.map(root.get("pickups"), file + " pickups").entrySet()) {
                    var fields = new TreeMap<String, String>();
                    for (var field : Yaml.map(entry.getValue(), file + " " + entry.getKey())
                            .entrySet()) {
                        Object raw = field.getValue();
                        if (raw instanceof Number || raw instanceof Boolean)
                            fields.put(field.getKey(), String.valueOf(raw));
                        else
                            fields.put(
                                    field.getKey(), Yaml.text(raw, file + " " + entry.getKey() + "." + field.getKey()));
                    }
                    if (pickups.putIfAbsent(entry.getKey(), fields) != null)
                        throw new IOException(file + ": duplicate loot pickup profile " + entry.getKey());
                }
                continue;
            }
            var root = Yaml.read(file);
            Yaml.fields(root, file.toString(), "format", "tables");
            if (!"1".equals(String.valueOf(root.get("format"))))
                throw new IOException(file + ": unsupported loot format");
            for (var entry : Yaml.map(root.get("tables"), file + " tables").entrySet()) {
                String id = entry.getKey();
                if (!id.matches("[a-z][a-z0-9_]{0,63}"))
                    throw new IOException(file + ": invalid loot table name " + id);
                var body = Yaml.map(entry.getValue(), file + " " + id);
                Yaml.fields(body, file + " " + id, "blocks", "per-member", "root");
                if (tables.putIfAbsent(id, new LootTable(id, node(file, id, body.get("root")))) != null)
                    throw new IOException(file + ": duplicate loot table " + id);
                boolean perMember = "true".equals(String.valueOf(body.getOrDefault("per-member", false)));
                if (body.containsKey("blocks"))
                    for (Object raw : Yaml.list(body.get("blocks"), file + " " + id + " blocks")) {
                        String config = Yaml.text(raw, file + " " + id + " block config");
                        if (blocks.putIfAbsent(config, id) != null)
                            throw new IOException(file + ": duplicate block loot config " + config);
                        if (perMember) perMemberBlocks.add(config);
                    }
            }
        }
        // Every table reference must resolve once the whole catalogue is known.
        for (var table : tables.values()) requireReferences(table, tables);
        for (var table : tables.values()) requirePickups(table.name(), table.root(), pickups);
        return new LootCatalog(tables, blocks, perMemberBlocks, pickups, minerals);
    }

    /** Read {@code minerals.yml}: the shared rarity ladder and every node's deposit pool. */
    private static void loadMinerals(Path file, Map<String, Mineral> minerals) throws IOException {
        var root = Yaml.read(file);
        Yaml.fields(root, file.toString(), "format", "weights", "minerals");
        if (!"1".equals(String.valueOf(root.get("format"))))
            throw new IOException(file + ": unsupported mineral format");
        var weights = new ArrayList<Weight>();
        for (Object raw : Yaml.list(root.get("weights"), file + " weights")) {
            var band = Yaml.map(raw, file + " weight");
            Yaml.fields(band, file + " weight", "start", "ideal", "weight");
            weights.add(new Weight(
                    Yaml.integer(band.getOrDefault("start", 0), file + " weight start"),
                    Yaml.integer(band.getOrDefault("ideal", 0), file + " weight ideal"),
                    Yaml.integer(band.get("weight"), file + " weight")));
        }
        // The native draw indexes rarity 1..4, so the ladder holds those entries and its
        // unused 0/5 neighbours when the client authored them.
        if (weights.size() < 5) throw new IOException(file + ": the mineral rarity ladder needs entries 1..4");
        for (var entry : Yaml.map(root.get("minerals"), file + " minerals").entrySet()) {
            String key = entry.getKey();
            if (!key.matches("[a-z][a-z0-9_]{0,63}")) throw new IOException(file + ": invalid mineral key " + key);
            var body = Yaml.map(entry.getValue(), file + " " + key);
            Yaml.fields(body, file + " " + key, "node", "color", "inventory", "deposits");
            String node = Yaml.text(body.get("node"), file + " " + key + " node");
            var deposits = new ArrayList<Deposit>();
            for (Object raw : Yaml.list(body.get("deposits"), file + " " + key + " deposits")) {
                var deposit = Yaml.map(raw, file + " " + key + " deposit");
                Yaml.fields(deposit, file + " " + key + " deposit", "size", "item", "name-key", "count");
                int size = Yaml.integer(deposit.get("size"), file + " " + key + " deposit size");
                if (size < 1 || size > 4)
                    throw new IOException(file + ": " + key + " deposit size must be the native rarity 1..4");
                deposits.add(new Deposit(
                        size,
                        Yaml.text(deposit.get("item"), file + " " + key + " deposit item"),
                        Yaml.text(deposit.get("name-key"), file + " " + key + " deposit name-key"),
                        Yaml.integer(deposit.get("count"), file + " " + key + " deposit count")));
            }
            if (deposits.isEmpty()) throw new IOException(file + ": " + key + " has no deposits");
            deposits.sort(java.util.Comparator.comparingInt(Deposit::size));
            if (minerals.putIfAbsent(
                            node,
                            new Mineral(
                                    key,
                                    node,
                                    Yaml.text(body.get("color"), file + " " + key + " color"),
                                    Yaml.text(body.get("inventory"), file + " " + key + " inventory"),
                                    deposits,
                                    weights))
                    != null) throw new IOException(file + ": duplicate mineral node config " + node);
        }
    }

    private static void requireReferences(LootTable table, Map<String, LootTable> tables) throws IOException {
        for (String reference : references(table.root())) {
            if (!tables.containsKey(reference))
                throw new IOException("Loot table " + table.name() + " references missing table " + reference);
        }
    }

    /** Every pickup a table can spawn needs a prepared profile; never invent one at runtime. */
    private static void requirePickups(String table, LootTable.Node node, Map<String, Map<String, String>> pickups)
            throws IOException {
        for (String config : configs(node)) {
            if (config.isEmpty()) continue;
            if (!pickups.containsKey(config) && !pickups.containsKey("default"))
                throw new IOException("Loot table " + table + " awards " + config
                        + ", which has no prepared pickup profile in content/loot/pickups.yml");
        }
    }

    private static List<String> configs(LootTable.Node node) {
        var result = new ArrayList<String>();
        collectConfigs(node, result);
        return result;
    }

    private static void collectConfigs(LootTable.Node node, List<String> configs) {
        switch (node.shape()) {
            case ITEM -> configs.add(node.config());
            case HEAL -> configs.add(node.config());
            case HEAT -> configs.add(node.config());
            case HEARTS -> node.steps().forEach(step -> configs.add(step.config()));
            case CROWNS -> node.steps().forEach(step -> configs.add(step.config()));
            default -> {}
        }
        for (var child : node.children()) collectConfigs(child, configs);
        for (var band : node.bands()) collectConfigs(band.then(), configs);
    }

    private static List<String> references(LootTable.Node node) {
        var result = new ArrayList<String>();
        collect(node, result);
        return result;
    }

    private static void collect(LootTable.Node node, List<String> references) {
        if (node.shape() == LootTable.Shape.TABLE) references.add(node.table());
        for (var child : node.children()) collect(child, references);
        for (var band : node.bands()) collect(band.then(), references);
    }

    /** One authored node: exactly one shape key plus its own fields. */
    private static LootTable.Node node(Path file, String table, Object raw) throws IOException {
        String where = file + " " + table;
        var map = Yaml.map(raw, where);
        if (map.size() != 1) throw new IOException(where + ": a loot node needs exactly one shape");
        var entry = map.entrySet().iterator().next();
        String shape = entry.getKey();
        Object value = entry.getValue();
        return switch (shape) {
            case "weighted" -> {
                var children = new ArrayList<LootTable.Node>();
                var weights = new ArrayList<Float>();
                for (Object item : Yaml.list(value, where + " weighted")) {
                    var weighted = Yaml.map(item, where + " weighted entry");
                    Yaml.fields(weighted, where + " weighted entry", "weight", "then");
                    weights.add(Yaml.decimal(weighted.get("weight"), where + " weight"));
                    children.add(node(file, table, weighted.get("then")));
                }
                yield LootTable.Node.weighted(children, weights);
            }
            case "equal", "sequence", "first" -> {
                var children = new ArrayList<LootTable.Node>();
                for (Object item : Yaml.list(value, where + " " + shape)) children.add(node(file, table, item));
                yield LootTable.Node.of(
                        switch (shape) {
                            case "equal" -> LootTable.Shape.EQUAL;
                            case "sequence" -> LootTable.Shape.SEQUENCE;
                            default -> LootTable.Shape.FIRST;
                        },
                        children);
            }
            case "optional" -> {
                var optional = Yaml.map(value, where + " optional");
                Yaml.fields(optional, where + " optional", "chance", "then");
                yield LootTable.Node.optional(
                        Yaml.decimal(optional.get("chance"), where + " chance"),
                        node(file, table, optional.get("then")));
            }
            case "depth" -> {
                var depth = Yaml.map(value, where + " depth");
                Yaml.fields(depth, where + " depth", "bottom", "top", "bands");
                var bands = new ArrayList<LootTable.DepthBand>();
                for (Object item : Yaml.list(depth.get("bands"), where + " depth bands")) {
                    var band = Yaml.map(item, where + " depth band");
                    Yaml.fields(band, where + " depth band", "depth", "then");
                    bands.add(new LootTable.DepthBand(
                            Yaml.integer(band.get("depth"), where + " depth band"),
                            node(file, table, band.get("then"))));
                }
                yield LootTable.Node.depth(
                        bands,
                        Yaml.decimal(depth.getOrDefault("bottom", 0), where + " bottom"),
                        Yaml.decimal(depth.getOrDefault("top", 0), where + " top"));
            }
            case "table" -> {
                var reference = Yaml.map(value, where + " table");
                Yaml.fields(reference, where + " table", "name", "count");
                yield LootTable.Node.table(
                        Yaml.text(reference.get("name"), where + " table name"),
                        Yaml.integer(reference.getOrDefault("count", 1), where + " table count"));
            }
            case "item" -> {
                var item = Yaml.map(value, where + " item");
                Yaml.fields(item, where + " item", "item", "config");
                yield LootTable.Node.item(
                        Yaml.text(item.get("item"), where + " item"),
                        Yaml.text(item.get("config"), where + " item config"));
            }
            case "heal" -> {
                var heal = Yaml.map(value, where + " heal");
                Yaml.fields(heal, where + " heal", "config", "amount");
                yield LootTable.Node.heal(
                        Yaml.text(heal.get("config"), where + " heal config"),
                        Yaml.integer(heal.get("amount"), where + " heal amount"));
            }
            case "crowns", "heat", "hearts" -> {
                var ladder = Yaml.map(value, where + " " + shape);
                Yaml.fields(ladder, where + " " + shape, "bands", "mean", "dev", "offset", "steps", "difficulty");
                var bands = new ArrayList<LootTable.Band>();
                for (Object item : Yaml.list(ladder.get("bands"), where + " " + shape + " bands")) {
                    var band = Yaml.map(item, where + " " + shape + " band");
                    Yaml.fields(band, where + " " + shape + " band", "depth", "min", "max");
                    bands.add(new LootTable.Band(
                            Yaml.integer(band.get("depth"), where + " band depth"),
                            Yaml.decimal(band.get("min"), where + " band min"),
                            Yaml.decimal(band.get("max"), where + " band max")));
                }
                var steps = new ArrayList<LootTable.ValueStep>();
                for (Object item : Yaml.list(ladder.get("steps"), where + " " + shape + " steps")) {
                    var step = Yaml.map(item, where + " " + shape + " step");
                    Yaml.fields(step, where + " " + shape + " step", "value", "item", "config");
                    steps.add(new LootTable.ValueStep(
                            Yaml.integer(step.get("value"), where + " step value"),
                            Yaml.text(step.get("item"), where + " step item"),
                            Yaml.text(step.get("config"), where + " step config")));
                }
                yield LootTable.Node.value(
                        switch (shape) {
                            case "crowns" -> LootTable.Shape.CROWNS;
                            case "heat" -> LootTable.Shape.HEAT;
                            default -> LootTable.Shape.HEARTS;
                        },
                        bands,
                        Yaml.decimal(ladder.getOrDefault("mean", 0.35), where + " mean"),
                        Yaml.decimal(ladder.getOrDefault("dev", 0.25), where + " dev"),
                        Yaml.integer(ladder.getOrDefault("offset", 0), where + " offset"),
                        Yaml.flag(ladder.getOrDefault("difficulty", false), where + " difficulty"),
                        steps);
            }
            case "nothing" -> LootTable.Node.empty(LootTable.Shape.NOTHING);
            case "refused" -> LootTable.Node.refused(Yaml.text(value, where + " refusal"));
            default -> throw new IOException(where + ": unsupported loot shape " + shape);
        };
    }

    /** The authored weight ladders; consumed by the rarity pools Phase 1 refuses. */
    public static Map<String, List<LootTable.Band>> weights(Path folder) throws IOException {
        Path file = folder.resolve("weights.yml");
        if (!Files.isRegularFile(file)) return Map.of();
        var root = Yaml.read(file);
        Yaml.fields(root, file.toString(), "format", "weights");
        var result = new TreeMap<String, List<LootTable.Band>>();
        for (var entry : Yaml.map(root.get("weights"), file + " weights").entrySet()) {
            var ladder = new ArrayList<LootTable.Band>();
            for (Object raw : Yaml.list(entry.getValue(), file + " " + entry.getKey())) {
                var band = Yaml.map(raw, file + " " + entry.getKey());
                ladder.add(new LootTable.Band(
                        Yaml.integer(band.getOrDefault("reach", 0), "reach"),
                        Yaml.decimal(band.getOrDefault("start", 0), "start"),
                        Yaml.decimal(band.getOrDefault("weight", 0), "weight")));
            }
            result.put(entry.getKey(), List.copyOf(ladder));
        }
        return Map.copyOf(result);
    }
}
