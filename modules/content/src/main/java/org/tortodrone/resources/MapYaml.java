package org.tortodrone.resources;

import static org.tortodrone.core.Yaml.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneContent;

/** Map-local editable intent combined with pinned native layout and source bindings. */
public final class MapYaml {
    private MapYaml() {}

    public record Prepared(Properties descriptor, Properties portals, Properties content, Path nativeDirectory) {}
    /** Scene types double as the required category folder under content/maps. {@code test} is the
     *  committed graphical-test scene kind; it runs with training-hall rules. */
    public static final Set<String> CATEGORIES = Set.of("town", "training", "level", "test");

    public static Map<Integer, Path> folders(Path maps) throws IOException {
        ContentFiles.safe(maps);
        if (!Files.isDirectory(maps)) throw new IOException("Missing maps: " + maps);
        var result = new TreeMap<Integer, Path>();
        var names = new HashSet<String>();
        int count = 0;
        try (var categories = Files.list(maps)) {
            var list = categories.sorted().toList();
            if (list.size() > CATEGORIES.size()) throw new IOException("Unexpected entry in map categories: " + maps);
            for (Path categoryFolder : list) {
                ContentFiles.safe(categoryFolder);
                String category = categoryFolder.getFileName().toString();
                if (!Files.isDirectory(categoryFolder) || !CATEGORIES.contains(category))
                    throw new IOException(
                            "Maps must be grouped under town, training or level; remove the legacy flat map folder: "
                                    + categoryFolder);
                try (var paths = Files.list(categoryFolder)) {
                    for (Path folder : paths.sorted().toList()) {
                        ContentFiles.safe(folder);
                        String folderName = folder.getFileName().toString();
                        if (!Files.isDirectory(folder) || !folderName.matches("[a-z][a-z0-9_]{0,63}"))
                            throw new IOException("Invalid map folder: " + folder);
                        // Startup-map and portal destinations resolve by folder name; a second
                        // folder with the same name in another category would be unreachable.
                        if (!names.add(folderName)) throw new IOException("Duplicate map folder name: " + folderName);
                        if (++count > 64) throw new IOException("Too many map folders");
                        var map = read(folder.resolve("map.yml"));
                        int id = integer(map.get("id"), folder + ": id");
                        String type = text(map.get("type"), folder + ": type");
                        if (!CATEGORIES.contains(type))
                            throw new IOException(folder + ": unsupported map type " + type);
                        if (!category.equals(type))
                            throw new IOException(folder + ": map type " + type + " must live under " + type + "/");
                        if (id <= 0 || result.putIfAbsent(id, folder) != null)
                            throw new IOException("Duplicate or invalid map ID: " + id);
                    }
                }
            }
        }
        return Collections.unmodifiableMap(result);
    }
    /** Resolve a map folder by its deployment name regardless of category. */
    public static Path folder(Path maps, String name) throws IOException {
        return folders(maps).values().stream()
                .filter(folder -> folder.getFileName().toString().equals(name))
                .findFirst()
                .orElseThrow(() -> new IOException("Map folder is missing: " + name));
    }

    public static Prepared prepare(Path folder, Path shared) throws IOException {
        return prepare(folder, shared, null);
    }

    public static Prepared prepare(Path folder, Path shared, org.tortodrone.core.character.ItemCatalog items)
            throws IOException {
        try {
            return prepareChecked(folder, shared, items);
        } catch (IOException | IllegalArgumentException invalid) {
            throw new IOException(folder + ": " + invalid.getMessage(), invalid);
        }
    }

    private static Prepared prepareChecked(Path folder, Path shared, org.tortodrone.core.character.ItemCatalog items)
            throws IOException {
        Path nativeDir = folder.resolve("native");
        var nativeMetadata = ContentFiles.properties(nativeDir.resolve("metadata.properties"));
        for (String key : nativeMetadata.stringPropertyNames())
            if (key.startsWith("sha256.")) {
                Path file = ContentFiles.relative(nativeDir, key.substring(7));
                if (!ContentFiles.digest(file).equals(nativeMetadata.getProperty(key)))
                    throw new IOException(file + ": native compatibility fingerprint mismatch; reimport this map");
            }
        for (String name : List.of("scene.dat", "bindings.json"))
            if (!nativeMetadata.containsKey("sha256." + name))
                throw new IOException(nativeDir + ": missing native fingerprint " + name);
        for (String key : List.of("scene-id", "zone-id", "zone-name", "name", "image", "kind", "version")) {
            String value = nativeMetadata.getProperty(key);
            if (value == null || value.isBlank() || value.length() > 256)
                throw new IOException("Missing or invalid native map identity: " + key);
        }
        if (Integer.parseInt(nativeMetadata.getProperty("zone-id")) <= 0)
            throw new IOException("Native zone-id must be positive");
        if (Files.exists(nativeDir.resolve("static-collision.properties"))
                && !nativeMetadata.containsKey("sha256.static-collision.properties"))
            throw new IOException("Static collision requires an internal native fingerprint");
        var bindings = map(Json.parseCatalog(Files.readString(nativeDir.resolve("bindings.json"))), "bindings");
        var p = new Properties();
        for (String key : nativeMetadata.stringPropertyNames())
            if (!key.startsWith("sha256.")) p.setProperty(key, nativeMetadata.getProperty(key));
        var map = read(folder.resolve("map.yml"));
        fields(map, folder + " map", "id", "name", "type", "zone", "defaultSpawn", "instances", "depth");
        if (integer(map.get("id"), "id") != Integer.parseInt(p.getProperty("scene-id")))
            throw new IOException(folder + ": map ID differs from native scene; reimport required");
        String kind = text(map.get("type"), "type");
        if (!CATEGORIES.contains(kind)) throw new IOException("Unsupported native scene kind: " + kind);
        if (!kind.equals(p.getProperty("kind")))
            throw new IOException(folder + ": native scene type cannot be changed");
        text(map.get("name"), "name");
        text(map.get("zone"), "zone");
        p.setProperty("instances", String.valueOf(integer(map.getOrDefault("instances", 1), "instances")));
        // Depth is a first-class loot/health input: tables resolve their band at this number.
        int depth = integer(map.getOrDefault("depth", 0), "depth");
        if (depth < 0 || depth > 1000) throw new IOException(folder + ": depth must be from 0 to 1000");
        if (nativeMetadata.containsKey("depth") && Integer.parseInt(nativeMetadata.getProperty("depth")) != depth)
            throw new IOException(folder + ": map depth differs from the imported native depth; reimport required");
        p.setProperty("depth", Integer.toString(depth));
        p.setProperty("scene-sha256", nativeMetadata.getProperty("sha256.scene.dat"));
        if (nativeMetadata.containsKey("sha256.static-collision.properties"))
            p.setProperty("static-collision-sha256", nativeMetadata.getProperty("sha256.static-collision.properties"));
        if (nativeMetadata.containsKey("sha256.collision.bin"))
            p.setProperty("exact-collision-sha256", nativeMetadata.getProperty("sha256.collision.bin"));
        else if (nativeMetadata.containsKey("sha256.static-collision.properties"))
            throw new IOException(
                    nativeDir + ": static collision exists without generated collision.bin; run generateCollision");
        String spawn = text(map.get("defaultSpawn"), "defaultSpawn");
        var portals = portals(folder, bindings, p.getProperty("scene-sha256"), spawn);
        String prefix = "entrance." + spawn + ".";
        if (!portals.containsKey(prefix + "x") || !portals.containsKey(prefix + "y"))
            throw new IOException(folder + ": defaultSpawn entrance is missing: " + spawn);
        for (String axis : List.of("x", "y")) p.setProperty("spawn-" + axis, portals.getProperty(prefix + axis));
        p.setProperty("spawn-rotation", portals.getProperty(prefix + "rotation"));
        var content = new Properties();
        content.setProperty("format", "1");
        content.setProperty("layout-sha256", p.getProperty("scene-sha256"));
        properties(content, "", map(bindings.get("mechanics"), "native mechanics"));
        var actors = read(folder.resolve("actors.yml"));
        fields(actors, folder + " actors", "actors");
        var nativeActors = map(bindings.get("actors"), "native actors");
        var editable = map(actors.get("actors"), "actors");
        var defaults = map(bindings.getOrDefault("actorDefaults", Map.of()), "native actor defaults");
        if (!defaults.isEmpty() && !defaults.keySet().equals(nativeActors.keySet()))
            throw new IOException("Native actor defaults are incomplete");
        var aliases = map(bindings.getOrDefault("actorAliases", Map.of()), "actor aliases");
        var aliasTargets = new HashSet<String>();
        for (var alias : aliases.entrySet())
            if (!alias.getKey().matches("[a-z][a-z0-9_]*")
                    || nativeActors.containsKey(alias.getKey())
                    || !nativeActors.containsKey(text(alias.getValue(), "alias target"))
                    || !aliasTargets.add(text(alias.getValue(), "alias target")))
                throw new IOException("Invalid or colliding actor alias: " + alias.getKey());
        var overrides = new LinkedHashMap<String, Map<String, Object>>();
        for (var edit : editable.entrySet()) {
            String id = aliases.containsKey(edit.getKey())
                    ? text(aliases.get(edit.getKey()), "actor binding")
                    : edit.getKey();
            if (!nativeActors.containsKey(id)
                    || overrides.putIfAbsent(id, map(edit.getValue(), "actor override")) != null)
                throw new IOException("Unknown or duplicate actor binding: " + edit.getKey());
        }
        if (defaults.isEmpty() && !overrides.keySet().equals(nativeActors.keySet()))
            throw new IOException(
                    folder + ": legacy actor defaults missing; retain all actors or prepare an updated candidate");
        var ids = new ArrayList<String>();
        List<?> order = list(
                bindings.getOrDefault(
                        "actorOrder",
                        new ArrayList<>(overrides.isEmpty() ? nativeActors.keySet() : overrides.keySet())),
                "native actor order");
        if (order.size() != nativeActors.size() || !new HashSet<>(order).equals(nativeActors.keySet()))
            throw new IOException("Native actor order is incomplete or duplicated");
        for (Object rawId : order) {
            String id = text(rawId, "native actor ID");
            ids.add(id);
            var fixed = map(nativeActors.get(id), "native actor " + id);
            var values = new LinkedHashMap<>(map(defaults.getOrDefault(id, Map.of()), "actor defaults " + id));
            var edits = new LinkedHashMap<>(overrides.getOrDefault(id, Map.of()));
            // Only proven engine controls receive semantic names. Technical overrides remain advanced.
            semantic(edits, "position", Map.of("x", "x", "y", "y"));
            semantic(
                    edits,
                    "monster",
                    Map.of(
                            "health",
                            values.containsKey("child.health") ? "child.health" : "health",
                            "attackIntervalMs",
                            values.containsKey("child.attack-interval") ? "child.attack-interval" : "attack-interval"));
            values.putAll(edits);
            var allowed = map(bindings.get("actorFields"), "actor fields");
            var names = list(allowed.get(id), "actor fields " + id);
            boolean monsterActor = "Monster".equals(fixed.get("kind")),
                    wanderActor = monsterActor || "Agent".equals(fixed.get("kind"));
            for (String field : values.keySet())
                if (!names.contains(field)
                        && !(monsterActor && field.equals("monster-type"))
                        && !(wanderActor && (field.startsWith("wander.") || field.equals("turn-rate"))))
                    throw new IOException(folder + ": unknown or immutable actor field " + id + "." + field);
            var types = new LinkedHashMap<>(
                    map(map(bindings.get("actorTypes"), "actor types").get(id), "actor types " + id));
            if (wanderActor)
                for (String field : values.keySet())
                    if (field.startsWith("wander.") || field.equals("turn-rate"))
                        types.putIfAbsent(field, field.equals("wander.kind") ? "text" : "number");
            for (var value : values.entrySet()) {
                String field = value.getKey();
                if (monsterActor && field.equals("monster-type")) {
                    text(value.getValue(), folder + " actor " + id + "." + field);
                    continue;
                }
                String type = text(types.get(field), "actor field type");
                if (type.equals("number")) {
                    float n = decimal(value.getValue(), folder + " actor " + id + "." + field);
                    if ((field.equals("health") || field.equals("child.health")) && n < 0)
                        throw new IOException("Actor health must be nonnegative: " + id);
                } else if (type.equals("boolean")) flag(value.getValue(), field);
                else text(value.getValue(), field);
            }
            properties(content, "entry." + id + ".", fixed);
            properties(content, "entry." + id + ".", values);
            if (values.containsKey("facing")) {
                content.remove("entry." + id + ".facing");
                content.setProperty("entry." + id + ".rotation", radians(values.get("facing")));
            }
            // Retain exact authored radians for inherited/unchanged headings.
            if (fixed.containsKey("rotation") && !edits.containsKey("facing"))
                content.setProperty("entry." + id + ".rotation", text(fixed.get("rotation"), "native rotation"));
        }
        content.setProperty("entries", String.join(",", ids));
        var sharedSections = new LinkedHashSet<String>();
        for (Object sharedSection : list(bindings.get("shared"), "shared definitions")) {
            String section = text(sharedSection, "shared section");
            if (!Set.of("trap-cycles", "statuses", "combat", "mechanics").contains(section))
                throw new IOException("Unknown shared section: " + section);
            if (!sharedSections.add(section)) throw new IOException("Duplicate shared section: " + section);
            // Shared mechanics merge after the engine tables so an opted-in map can
            // refine a shared combat value, but before its own mechanics.yml.
            if (section.equals("mechanics")) continue;
            var data = read(shared.resolve(section + ".yml"));
            fields(data, section, section.equals("trap-cycles") ? "cycles" : "properties");
            var sharedValues = map(data.values().iterator().next(), section);
            Path statusDefaults = shared.getParent().resolve("_internal/statuses.json");
            if (section.equals("statuses") && sharedValues.isEmpty() && !Files.isRegularFile(statusDefaults))
                throw new IOException("Missing native status defaults: " + statusDefaults);
            if (section.equals("statuses") && Files.exists(statusDefaults)) {
                var nativeValues = map(Json.parseCatalog(Files.readString(statusDefaults)), "native status defaults");
                var effective = new LinkedHashMap<>(nativeValues);
                for (var override : sharedValues.entrySet()) {
                    if (!(nativeValues.get(override.getKey()) instanceof Number))
                        throw new IOException("Unknown or immutable status field: " + override.getKey());
                    decimal(override.getValue(), "advanced status override");
                    effective.put(override.getKey(), override.getValue());
                }
                sharedValues = effective;
            }
            if (section.equals("combat") && sharedValues.containsKey("gear")) {
                var gear = map(sharedValues.get("gear"), "gear");
                if (gear.keySet().stream().anyMatch(k -> !k.contains("/")))
                    sharedValues.put(
                            "gear",
                            ItemReferences.gear(
                                    gear,
                                    items == null
                                            ? ItemYaml.load(shared.getParent().resolve("items"))
                                            : items,
                                    false,
                                    shared + " → gear"));
            }
            properties(content, section.equals("trap-cycles") ? "cycle." : "", sharedValues);
        }
        Path itemActions = shared.getParent().resolve("_internal/item-actions.json");
        if (Files.exists(itemActions)) {
            var actionRoot = ItemYaml.json(itemActions);
            fields(actionRoot, itemActions.toString(), "format", "actions", "stats");
            if (integer(actionRoot.get("format"), "item action format") != 1)
                throw new IOException("Unknown item action format");
            var actions = map(actionRoot.get("actions"), "item actions");
            var counters = map(actionRoot.getOrDefault("stats", Map.of()), "item stat counters");
            for (String index : content.getProperty("items", "").split(",")) {
                String config = content.getProperty("item." + index + ".config");
                if (config == null) continue;
                Object action = actions.get(config);
                if (action != null) {
                    String graph = text(action, "item action");
                    if (!org.tortodrone.core.world.ItemUseRules.usable(FireCatalog.actionJson(graph)))
                        throw new IOException("Unsupported executable capsule graph");
                    content.setProperty("item." + index + ".use-action", graph);
                }
                // The native IncrementStat action targets the activator. It is a lifetime
                // counter, not scene simulation, so it is carried beside the executable graph.
                Object counter = counters.get(config);
                if (counter != null) {
                    var values = map(counter, "item stat counter " + config);
                    fields(values, "item stat counter " + config, "stat", "delta");
                    String stat = text(values.get("stat"), "item stat counter stat");
                    try {
                        org.tortodrone.core.character.NativeStats.ordinal(stat);
                    } catch (IllegalArgumentException invalid) {
                        throw new IOException(itemActions + ": unknown lifetime stat " + stat, invalid);
                    }
                    int delta = integer(values.get("delta"), "item stat counter delta");
                    if (delta < 1 || delta > 1_000_000)
                        throw new IOException(itemActions + ": invalid lifetime stat delta");
                    if (!content.getProperty("item." + index + ".kind", "").equals("capsule"))
                        throw new IOException(itemActions + ": lifetime stat counter on a non-capsule item: " + config);
                    content.setProperty("item." + index + ".stat", stat);
                    content.setProperty("item." + index + ".stat-delta", Integer.toString(delta));
                }
            }
        }
        Path itemUse = shared.getParent().resolve("_internal/item-use.json");
        if (Files.exists(itemUse)) {
            var root = ItemYaml.json(itemUse);
            fields(root, itemUse.toString(), "format", "items");
            if (integer(root.get("format"), "item use format") != 1) throw new IOException("Unknown item use format");
            var uses = map(root.get("items"), "item use definitions");
            var indexes = new LinkedHashMap<String, String>();
            var itemOrder = new ArrayList<String>();
            int next = 0;
            for (String index : content.getProperty("items", "").split(",")) {
                if (index.isBlank()) continue;
                itemOrder.add(index);
                int value;
                try {
                    value = Integer.parseInt(index);
                } catch (NumberFormatException invalid) {
                    throw new IOException("Invalid scene item index: " + index, invalid);
                }
                if (value < 0) throw new IOException("Invalid scene item index: " + index);
                next = Math.max(next, value + 1);
                indexes.putIfAbsent(content.getProperty("item." + index + ".config", ""), index);
            }
            for (var entry : uses.entrySet()) {
                String config = entry.getKey(), index = indexes.get(config);
                var definition = map(entry.getValue(), "item use " + config);
                String useKind = text(definition.get("kind"), "item use kind");
                if (!Set.of("heal", "lethal", "spawn-actor", "lift").contains(useKind))
                    throw new IOException("Unsupported item use kind: " + config + " " + useKind);
                if (index == null) {
                    index = Integer.toString(next++);
                    indexes.put(config, index);
                    itemOrder.add(index);
                    content.setProperty("item." + index + ".config", config);
                } else {
                    String existing = content.getProperty("item." + index + ".kind", "");
                    if (!existing.isBlank() && !existing.equals(useKind))
                        throw new IOException(
                                folder + ": scene item " + config + " already has a different prepared kind");
                }
                properties(content, "item." + index + ".", definition);
                // The catalogue key is the native item config used by the use activity.
                content.setProperty("item." + index + ".config", config);
                var fields = new TreeMap<String, String>();
                String itemPrefix = "item." + index + ".";
                for (String key : content.stringPropertyNames())
                    if (key.startsWith(itemPrefix))
                        fields.put(key.substring(itemPrefix.length()), content.getProperty(key));
                org.tortodrone.core.world.ItemUseRules.validate(new SceneContent.Spec(fields));
            }
            content.setProperty("items", String.join(",", itemOrder));
        }
        var allowedMechanics = list(bindings.get("mechanicFields"), "mechanic fields");
        if (sharedSections.contains("mechanics")) {
            var data = read(shared.resolve("mechanics.yml"));
            fields(data, "mechanics", "properties");
            var values = map(data.get("properties"), "mechanics");
            for (String field : values.keySet())
                if (!allowedMechanics.contains(field))
                    throw new IOException(folder + ": unknown shared mechanic field " + field);
            properties(content, "", values);
        }
        var mechanics = Files.exists(folder.resolve("mechanics.yml"))
                ? read(folder.resolve("mechanics.yml"))
                : Map.<String, Object>of("properties", Map.of());
        fields(mechanics, folder + " mechanics", "properties");
        var local = map(mechanics.get("properties"), "mechanics");
        for (String field : local.keySet())
            if (!allowedMechanics.contains(field)) throw new IOException(folder + ": unknown mechanic field " + field);
        properties(content, "", local);
        var npcBindings = map(bindings.get("npcs"), "native NPCs");
        var seen = new HashSet<String>();
        var sharedDialogues = dialogues(shared);
        Path npcDirectory = folder.resolve("npcs");
        ContentFiles.safe(npcDirectory);
        if (Files.exists(npcDirectory))
            try (var files = Files.list(npcDirectory)) {
                var paths = files.sorted().toList();
                if (paths.size() > 256) throw new IOException("Too many NPC files: " + folder);
                for (Path file : paths) {
                    if (!file.getFileName().toString().endsWith(".yml"))
                        throw new IOException("Unexpected NPC file: " + file);
                    var npc = read(file);
                    fields(npc, file.toString(), "id", "dialogue");
                    String id = text(npc.get("id"), file + " id");
                    if (!seen.add(id) || !npcBindings.containsKey(id))
                        throw new IOException(file + ": duplicate or unknown NPC binding " + id);
                    npc(content, id, npc, map(npcBindings.get(id), file + " native binding"), sharedDialogues);
                }
            }
        if (!seen.equals(npcBindings.keySet()))
            throw new IOException(folder + ": missing NPC definitions: " + npcBindings.keySet());
        content.setProperty("dialogues", String.join(",", new TreeSet<>(seen)));
        return new Prepared(p, portals, content, nativeDir);
    }
    /** Destination names are filesystem-local; resolve them across the map category folders. */
    private static Path destinationFolder(Path folder, String name) throws IOException {
        Path direct = folder.getParent().resolve(name);
        if (Files.isRegularFile(direct.resolve("map.yml"))) return direct;
        Path maps = folder.getParent().getParent();
        for (String category : CATEGORIES) {
            Path candidate = maps.resolve(category).resolve(name);
            if (Files.isRegularFile(candidate.resolve("map.yml"))) return candidate;
        }
        throw new IOException(folder + ": destination map is missing: " + name);
    }

    private static void semantic(Map<String, Object> edits, String group, Map<String, String> fields)
            throws IOException {
        if (!edits.containsKey(group)) return;
        var values = map(edits.remove(group), "actor " + group);
        for (var value : values.entrySet()) {
            String target = fields.get(value.getKey());
            if (target == null || edits.putIfAbsent(target, value.getValue()) != null)
                throw new IOException("Unknown or duplicate actor field " + group + "." + value.getKey());
        }
    }

    private static Properties portals(Path folder, Map<String, Object> bindings, String digest, String defaultSpawn)
            throws IOException {
        var root = read(folder.resolve("portals.yml"));
        fields(root, folder + " portals", "entrances", "portals");
        var p = new Properties();
        p.setProperty("format", "2");
        p.setProperty("layout-sha256", digest);
        var entrances = map(root.get("entrances"), "entrances");
        var arrivals = new ArrayList<String>();
        for (var entry : entrances.entrySet()) {
            var v = map(entry.getValue(), "entrance");
            fields(v, "entrance " + entry.getKey(), "id", "x", "y", "facing");
            if (v.containsKey("id")) arrivals.add(entry.getKey());
            else if (!entry.getKey().equals(defaultSpawn))
                throw new IOException("Named travel entrance requires a verified native ID: " + entry.getKey());
            properties(p, "entrance." + entry.getKey() + ".", v);
            p.remove("entrance." + entry.getKey() + ".facing");
            String rotation = radians(v.getOrDefault("facing", 0));
            var nativeAngles = map(bindings.getOrDefault("entranceAngles", Map.of()), "native entrance angles");
            if (nativeAngles.containsKey(entry.getKey())) {
                var angle = map(nativeAngles.get(entry.getKey()), "entrance angle");
                if (decimal(v.getOrDefault("facing", 0), "facing")
                        == decimal(angle.get("displayDegrees"), "display degrees"))
                    rotation = text(angle.get("radians"), "native radians");
            }
            p.setProperty("entrance." + entry.getKey() + ".rotation", rotation);
        }
        p.setProperty("entrances", String.join(",", arrivals));
        var portals = map(root.get("portals"), "portals");
        var nativeIds = new ArrayList<String>();
        var aliases = map(bindings.getOrDefault("portalAliases", Map.of()), "portal aliases");
        var geometries = map(bindings.get("portals"), "native portals");
        for (var entry : portals.entrySet()) {
            String id = text(aliases.getOrDefault(entry.getKey(), entry.getKey()), "native portal ID"),
                    prefix = "trigger." + id + ".";
            if (nativeIds.contains(id)) throw new IOException("Duplicate native portal trigger: " + id);
            nativeIds.add(id);
            var v = map(entry.getValue(), "portal " + id);
            fields(v, "portal " + id, "destination", "entrance");
            if (!geometries.containsKey(id))
                throw new IOException(folder + ": portal has no verified native trigger: " + id);
            properties(p, prefix, map(geometries.get(id), "portal geometry"));
            Object destination = v.get("destination");
            int scene;
            if (destination instanceof Number) scene = integer(destination, "destination");
            else {
                String name = text(destination, "destination");
                if (!name.matches("[a-z][a-z0-9_]{0,63}"))
                    throw new IOException("Invalid destination map name: " + name);
                scene = integer(
                        read(destinationFolder(folder, name).resolve("map.yml")).get("id"), "destination ID");
            }
            p.setProperty(prefix + "scene", Integer.toString(scene));
            p.setProperty(prefix + "entrance", text(v.get("entrance"), "entrance"));
        }
        p.setProperty("triggers", String.join(",", nativeIds));
        return p;
    }
    /** Opt-in dialogue bodies; an NPC uses one with {@code dialogue: {shared: <name>}}. */
    private static Map<String, Map<String, Object>> dialogues(Path shared) throws IOException {
        Path file = shared.resolve("dialogues.yml");
        if (!Files.exists(file)) return Map.of();
        ContentFiles.safe(file);
        var data = read(file);
        fields(data, "shared dialogues", "dialogues");
        var result = new LinkedHashMap<String, Map<String, Object>>();
        for (var row : map(data.get("dialogues"), "shared dialogues").entrySet()) {
            String name = row.getKey();
            if (!name.matches("[a-z][a-z0-9_]{0,63}")) throw new IOException("Invalid shared dialogue: " + name);
            var body = map(row.getValue(), name);
            fields(body, "shared dialogue " + name, "initial", "nodes");
            if (result.put(name, body) != null) throw new IOException("Duplicate shared dialogue: " + name);
        }
        return Map.copyOf(result);
    }

    private static void npc(
            Properties p,
            String id,
            Map<String, Object> yaml,
            Map<String, Object> nativeNpc,
            Map<String, Map<String, Object>> sharedDialogues)
            throws IOException {
        String prefix = "dialogue." + id + ".";
        properties(p, prefix, map(nativeNpc.get("properties"), "NPC properties"));
        var dialogue = map(yaml.get("dialogue"), "dialogue " + id);
        if (dialogue.containsKey("shared")) {
            fields(dialogue, "dialogue " + id, "shared");
            String reference = text(dialogue.get("shared"), "dialogue " + id + " shared");
            dialogue = sharedDialogues.get(reference);
            if (dialogue == null) throw new IOException("Unknown shared dialogue: " + reference);
        } else fields(dialogue, "dialogue " + id, "initial", "nodes");
        p.setProperty(prefix + "initial", text(dialogue.get("initial"), "initial"));
        var nodes = map(dialogue.get("nodes"), "nodes");
        var nativeNodes = map(nativeNpc.get("nodes"), "native nodes");
        var ids = new ArrayList<String>();
        int index = 0;
        for (var entry : nodes.entrySet()) {
            String nodeId = entry.getKey(), np = prefix + "node." + index + ".";
            ids.add(Integer.toString(index++));
            var node = map(entry.getValue(), "node " + nodeId);
            fields(node, "node " + nodeId, "text", "responses");
            var nativeNode = map(
                    nativeNodes.getOrDefault(nodeId, Map.of("properties", Map.of(), "responses", List.of())),
                    "native node");
            properties(p, np, map(nativeNode.get("properties"), "node effects"));
            p.setProperty(np + "name", nodeId);
            p.setProperty(np + "message", line(node.get("text"), nativeNode, nativeNpc));
            var responses = list(node.getOrDefault("responses", List.of()), "responses");
            var nativeResponses = list(nativeNode.get("responses"), "native responses");
            p.setProperty(np + "responses", Integer.toString(responses.size()));
            for (int i = 0; i < responses.size(); i++) {
                var response = map(responses.get(i), "response");
                fields(response, "response", "text", "next", "close", "action");
                var nr = i < nativeResponses.size()
                        ? map(nativeResponses.get(i), "native response")
                        : Map.<String, Object>of();
                String rp = np + "response." + i + ".";
                p.setProperty(rp + "text", line(response.get("text"), nr, nativeNpc));
                boolean close = Boolean.TRUE.equals(response.get("close"));
                if (response.containsKey("close")) flag(response.get("close"), "close");
                if (close && response.containsKey("next")) throw new IOException("Response cannot both close and jump");
                p.setProperty(rp + "destination", close ? "" : text(response.getOrDefault("next", ""), "next"));
                if (response.containsKey("action")) {
                    int action = integer(response.get("action"), "action");
                    if (action < 0 || action >= nativeResponses.size())
                        throw new IOException("Unknown native response action");
                    var source = map(nativeResponses.get(action), "native action");
                    properties(p, rp, map(source.getOrDefault("properties", Map.of()), "action properties"));
                } else if (nr.containsKey("properties")
                        && !map(nr.get("properties"), "native action").isEmpty())
                    throw new IOException(
                            "NPC service action removed; retain action reference for " + id + " / " + nodeId);
            }
        }
        p.setProperty(prefix + "nodes", String.join(",", ids));
    }

    private static String line(Object value, Map<String, Object> original, Map<String, Object> nativeNpc)
            throws IOException {
        String text = text(value, "dialogue text");
        if (text.isBlank()) throw new IOException("Dialogue text must not be empty");
        if (text.equals(original.get("defaultText"))) return text(original.get("key"), "localization key");
        // The installed Conversation window calls MessageBundle.get(key, knightName)
        // for messages AND responses. That overload bypasses '~' literal decoding.
        for (Object raw : map(nativeNpc.get("nodes"), "native nodes").values()) {
            var node = map(raw, "node");
            if (text.equals(node.get("defaultText"))) return text(node.get("key"), "localization key");
            for (Object r : list(node.get("responses"), "responses")) {
                var response = map(r, "response");
                if (text.equals(response.get("defaultText"))) return text(response.get("key"), "localization key");
            }
        }
        throw new IOException(
                "Unmodified stock ConversationDialog formats messages and responses as localization keys with the knight name; arbitrary literal dialogue text is unsupported. Choose verified text already present in this NPC's native localization bindings.");
    }

    private static String radians(Object degrees) throws IOException {
        float d = decimal(degrees, "facing (degrees)");
        if (d < -180 || d > 180) throw new IOException("Facing must be from -180 to 180 degrees");
        return Float.toString((float) Math.toRadians(d));
    }

    public static void properties(Properties p, String prefix, Map<String, Object> values) throws IOException {
        for (var e : values.entrySet()) {
            if (e.getValue() instanceof Map<?, ?>) properties(p, prefix + e.getKey() + ".", map(e.getValue(), prefix));
            else {
                Object value = e.getValue();
                if (!(value instanceof String || value instanceof Number || value instanceof Boolean))
                    throw new IOException("Expected scalar property: " + prefix + e.getKey());
                p.setProperty(
                        prefix + e.getKey(),
                        value instanceof Number
                                ? new java.math.BigDecimal(value.toString())
                                        .stripTrailingZeros()
                                        .toPlainString()
                                : value.toString());
            }
        }
    }
}
