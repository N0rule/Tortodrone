package org.tortodrone.resources;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import org.tortodrone.core.Yaml;

/**
 * Stock town-destination tokens mapped to deployment maps.
 *
 * <p>The unmodified client sends its own destination token (for example {@code training} or
 * {@code lab}) through KnightMarshaller 7. Which deployed scene answers that token is content:
 * {@code content/shared/destinations.yml} maps the token to a folder name under
 * {@code content/maps}. Tokens without an entry still fall back to a town whose title ends in
 * the token, so adding a town map needs no alias.
 */
final class DestinationYaml {
    private DestinationYaml() {}

    static Map<String, Integer> load(Path shared, Map<Integer, Path> folders) throws IOException {
        Path file = shared.resolve("destinations.yml");
        if (!Files.exists(file)) return Map.of();
        var root = Yaml.read(file);
        Yaml.fields(root, file.toString(), "destinations");
        var byFolder = new TreeMap<String, Integer>();
        for (var entry : folders.entrySet())
            byFolder.put(entry.getValue().getFileName().toString(), entry.getKey());
        var result = new TreeMap<String, Integer>();
        for (var row : Yaml.map(root.get("destinations"), "destinations").entrySet()) {
            String token = row.getKey();
            if (!token.matches("[a-z][a-z0-9_]{0,63}"))
                throw new IOException(file + ": invalid destination token " + token);
            String folder = Yaml.text(row.getValue(), "destination " + token);
            if (!folder.matches("[a-z][a-z0-9_]{0,63}"))
                throw new IOException(file + ": invalid destination map for " + token);
            Integer id = byFolder.get(folder);
            if (id == null) throw new IOException(file + ": destination " + token + " names a missing map: " + folder);
            if (result.putIfAbsent(token, id) != null)
                throw new IOException(file + ": duplicate destination token " + token);
        }
        return Collections.unmodifiableMap(result);
    }
}
