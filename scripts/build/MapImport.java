import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Source-checkout native importer; the installed game is read-only through StockTools. */
public final class MapImport {
    public static void main(String[] args) throws Exception {
        boolean replace = false;
        var rest = new ArrayList<String>();
        for (String arg : args)
            if (arg.equals("--replace")) replace = true;
            else rest.add(arg);
        String depth = null, kind = null, id = null;
        for (int i = 0; i < rest.size(); i++)
            if (rest.get(i).equals("--depth") && i + 1 < rest.size()) {
                depth = rest.get(i + 1);
                rest.remove(i);
                rest.remove(i);
                break;
            }
        for (int i = 0; i < rest.size(); i++)
            if (rest.get(i).equals("--kind") && i + 1 < rest.size()) {
                kind = rest.get(i + 1);
                if (!java.util.Set.of("town", "training", "level", "test").contains(kind))
                    throw new IllegalArgumentException("--kind must be town, training, level or test");
                rest.remove(i);
                rest.remove(i);
                break;
            }
        for (int i = 0; i < rest.size(); i++)
            if (rest.get(i).equals("--id") && i + 1 < rest.size()) {
                id = rest.get(i + 1);
                if (!id.matches("[1-9][0-9]{0,9}"))
                    throw new IllegalArgumentException("--id must be a positive scene id");
                rest.remove(i);
                rest.remove(i);
                break;
            }
        if (rest.size() != 6 && rest.size() != 8)
            throw new IllegalArgumentException(
                    "Usage: java scripts/build/MapImport.java game-directory scene.dat deployment map_name zone-id"
                            + " native-zone-name [spawn-x spawn-y] [--depth N] [--kind K] [--id N] [--replace]");
        Path scratch = Files.createTempDirectory("tortodrone-native-import-");
        try {
            Path prepared = scratch.resolve("prepared");
            String java = Path.of(System.getProperty("java.home"), "bin/java").toString();
            var scene = new ArrayList<>(List.of(
                    java,
                    "-cp",
                    deploymentJar(),
                    "scripts/build/StockTools.java",
                    "scene",
                    rest.get(0),
                    rest.get(1),
                    prepared.toString(),
                    rest.get(4),
                    rest.get(5)));
            if (rest.size() == 8) {
                scene.add(rest.get(6));
                scene.add(rest.get(7));
            }
            if (depth != null) {
                scene.add("--depth");
                scene.add(depth);
            }
            if (kind != null) {
                scene.add("--kind");
                scene.add(kind);
            }
            if (id != null) {
                scene.add("--id");
                scene.add(id);
            }
            scene.add("--content");
            run(scene);
            var install = new ArrayList<>(List.of(
                    java,
                    "-cp",
                    deploymentJar(),
                    "org.tortodrone.resources.MapImport",
                    prepared.toString(),
                    rest.get(2),
                    rest.get(3),
                    rest.get(0)));
            if (replace) install.add("--replace");
            run(install);
        } finally {
            try (var paths = Files.walk(scratch)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
    /** Deployment JAR; TORTODRONE_DEPLOYMENT overrides the dist/ default. */
    private static String deploymentJar() {
        return Path.of(System.getenv().getOrDefault("TORTODRONE_DEPLOYMENT", "dist"), "tortodrone.jar")
                .toString();
    }

    private static void run(List<String> command) throws Exception {
        if (new ProcessBuilder(command).inheritIO().start().waitFor() != 0)
            throw new IOException("Native map preparation failed; no map published");
    }
}
