package org.tortodrone.resources;

import static org.tortodrone.core.Yaml.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;
import org.tortodrone.core.mission.MissionCatalog;

/** Content-layout policy for the mission catalogue: one folder per mission under
 *  {@code content/missions/}, shared rows under {@code content/shared/missions/}, shared
 *  generic and rotating gate summaries in {@code content/shared/gates.yml}, and the exact
 *  refusal rules for anything else. Parsing and cross-reference validation stay in
 *  {@link MissionYaml}. */
final class MissionLayout {
    private MissionLayout() {}

    static MissionYaml.Definitions definitions(Path content) throws IOException {
        var b = new MissionYaml.Building();
        Path shared = content.resolve("shared/missions");
        for (String name : List.of("groups.yml", "properties.yml")) {
            Path file = shared.resolve(name);
            if (Files.notExists(file)) continue;
            var root = read(file);
            var sections = root.keySet();
            if (sections.size() != 1) throw new IOException(file + ": expected one of groups or properties");
            String section = sections.iterator().next();
            if (!section.equals("groups") && !section.equals("properties"))
                throw new IOException(file + ": expected one of groups or properties");
            MissionYaml.merge(b, section, root, file);
        }
        Path sharedGates = content.resolve("shared/gates.yml");
        if (Files.exists(sharedGates)) {
            var root = read(sharedGates);
            var sections = root.keySet();
            if (sections.size() != 1 || !sections.contains("gates"))
                throw new IOException(sharedGates + ": expected one gates section");
            MissionYaml.merge(b, "gates", root, sharedGates);
        }
        var exchanges = exchanges(content.resolve("_internal/mission-recipes.json"));
        Path directory = content.resolve("missions");
        if (Files.notExists(directory)) return MissionYaml.finish(directory, b, exchanges);
        ContentFiles.safe(directory);
        if (!Files.isDirectory(directory)) throw new IOException("Mission catalogue is not a directory: " + directory);
        try (var paths = Files.list(directory)) {
            for (Path entry : paths.sorted().toList()) {
                if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException(
                            directory + ": flat mission files are not supported; expected one folder per mission: "
                                    + entry.getFileName());
                if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException(directory + ": invalid mission entry: " + entry.getFileName());
                String id = entry.getFileName().toString();
                if (!id.matches("[a-z][a-z0-9_]{0,127}"))
                    throw new IOException(directory + ": invalid mission folder name " + id);
                missionFolder(entry, id, b);
            }
        }
        return MissionYaml.finish(directory, b, exchanges);
    }

    /** Read the resolved native choose-exchange pools; a leading header is not supported because
     *  this file is pure JSON like the other {@code _internal} catalogues. */
    private static Map<String, MissionCatalog.ExchangeCandidates> exchanges(Path file) throws IOException {
        if (Files.notExists(file)) return Map.of();
        ContentFiles.safe(file);
        var root = map(Json.parse(Files.readString(file)), file.toString());
        var result = new TreeMap<String, MissionCatalog.ExchangeCandidates>();
        for (var row : root.entrySet()) {
            String id = row.getKey();
            if (!id.matches("[a-z][a-z0-9_]{0,127}")) throw new IOException(file + ": invalid mission id " + id);
            var data = map(row.getValue(), file + " " + id);
            fields(data, file + " " + id, "base", "choices");
            var choices = new ArrayList<MissionCatalog.ExchangeCandidate>();
            for (Object raw : list(data.get("choices"), file + " " + id + " choices")) {
                if (choices.size() >= 64) throw new IOException(file + ": too many choices for " + id);
                var choice = map(raw, file + " " + id + " choice");
                fields(choice, file + " " + id + " choice", "rarity", "choose", "recipes", "candidates");
                var recipes = new ArrayList<String>();
                for (Object rawRef : list(choice.get("recipes"), file + " " + id + " recipes")) {
                    if (recipes.size() >= 64) throw new IOException(file + ": too many recipes for " + id);
                    var ref = map(rawRef, file + " " + id + " recipe");
                    fields(ref, file + " " + id + " recipe", "name", "arguments");
                    recipes.add(text(ref.get("name"), file + " " + id + " recipe name"));
                }
                choices.add(new MissionCatalog.ExchangeCandidate(
                        integer(choice.get("rarity"), file + " " + id + " rarity"),
                        integer(choice.get("choose"), file + " " + id + " choose"),
                        recipes,
                        ingredients(choice.get("candidates"), file + " " + id + " candidates")));
            }
            var candidates = new MissionCatalog.ExchangeCandidates(
                    ingredients(data.get("base"), file + " " + id + " base"), choices);
            if (result.putIfAbsent(id, candidates) != null) throw new IOException(file + ": duplicate mission " + id);
        }
        return result;
    }

    private static List<MissionCatalog.Ingredient> ingredients(Object raw, String where) throws IOException {
        var result = new ArrayList<MissionCatalog.Ingredient>();
        for (Object value : list(raw, where)) {
            if (result.size() >= 512) throw new IOException(where + ": too many ingredients");
            var row = map(value, where);
            fields(row, where, "item", "count");
            result.add(new MissionCatalog.Ingredient(
                    text(row.get("item"), where + " item"), integer(row.get("count"), where + " count")));
        }
        return result;
    }

    private static void missionFolder(Path folder, String id, MissionYaml.Building b) throws IOException {
        Path missionFile = null, grantsFile = null, comlinkFile = null, routeFile = null;
        try (var paths = Files.list(folder)) {
            for (Path entry : paths.sorted().toList()) {
                String name = entry.getFileName().toString();
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException(folder + ": unknown mission folder entry " + name);
                switch (name) {
                    case "mission.yml" -> missionFile = entry;
                    case "grants.yml" -> grantsFile = entry;
                    case "comlink.yml" -> comlinkFile = entry;
                    case "route.yml" -> routeFile = entry;
                    case "objectives.yml" ->
                        throw new IOException(
                                folder + ": objectives.yml is not supported until the objective subsystem exists");
                    default -> throw new IOException(folder + ": unknown mission file " + name);
                }
            }
        }
        if (missionFile == null) throw new IOException(folder + ": missing mission.yml");
        MissionYaml.merge(b, "missions", single(missionFile, "missions", id), missionFile);
        if (grantsFile != null) MissionYaml.merge(b, "grants", single(grantsFile, "grants", id), grantsFile);
        if (comlinkFile != null) MissionYaml.merge(b, "comlinks", single(comlinkFile, "comlinks", id), comlinkFile);
        if (routeFile != null) MissionYaml.merge(b, "routes", single(routeFile, "routes", id), routeFile);
    }

    /** One section holding exactly one row, whose key is the folder's mission id. */
    private static Map<String, Object> single(Path file, String section, String id) throws IOException {
        var root = read(file);
        var sections = root.keySet();
        if (sections.size() != 1 || !sections.contains(section))
            throw new IOException(file + ": expected one " + section + " section");
        var rows = map(root.get(section), file + " " + section);
        if (rows.size() != 1) throw new IOException(file + ": expected exactly one " + section + " row");
        if (!rows.keySet().iterator().next().equals(id))
            throw new IOException(file + ": mission id does not match folder " + id);
        return root;
    }
}
