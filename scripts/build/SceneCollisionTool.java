import com.threerings.config.ConfigManager;
import com.threerings.tudey.data.TudeySceneModel;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Build-time exact collision for an already-installed unified map.
 *
 * <p>Unlike {@link MapCompiler}, this never rewrites portals, actors or YAML. It reads the pinned
 * {@code native/scene.dat}, asks the stock exporter for the native tile masks and placeable
 * shapes, then writes {@code static-collision.properties} and {@code collision.bin}. Existing
 * hand-verified travel data stays exactly as it was.
 */
public final class SceneCollisionTool {
    public static void main(String[] args) throws Exception {
        boolean force = false;
        var rest = new ArrayList<String>();
        for (String arg : args)
            if (arg.equals("--force")) force = true;
            else rest.add(arg);
        if (rest.size() != 2)
            throw new IllegalArgumentException("Usage: SceneCollisionTool <game-directory|-> <maps-root> [--force]");
        Path game = rest.get(0).isBlank() || rest.get(0).equals("-") ? null : Path.of(rest.get(0));
        if (game == null)
            game = org.tortodrone.server.SteamClientLocator.find(org.tortodrone.server.SteamClientLocator.roots(
                            Path.of(System.getProperty("user.home")), System.getProperty("os.name"), System.getenv()))
                    .orElseThrow(() -> new IOException("Spiral Knights was not found; pass its install directory"));
        System.out.println("Using client: " + game);
        var manager = config(game);
        int count = 0;
        // A maps root holds one directory per map category and each of those one per map, so the
        // walk has to descend; listing the root alone found no scene at all.
        for (Path folder : mapFolders(Path.of(rest.get(1)))) {
            try {
                Path nativeDir = folder.resolve("native");
                if (!Files.isRegularFile(nativeDir.resolve("scene.dat"))) continue;
                Path staticCollision = nativeDir.resolve("static-collision.properties");
                if (Files.exists(staticCollision) && !force) {
                    System.out.println("SKIP: " + folder + " already has static collision");
                    continue;
                }
                if (Files.exists(staticCollision)) Files.delete(staticCollision);
                byte[] layout = Files.readAllBytes(nativeDir.resolve("scene.dat"));
                if (layout.length < 16 || layout[0] != (byte) 0xfa || layout[1] != (byte) 0xce)
                    throw new IOException("Not a Clyde scene: " + folder);
                var scene = (TudeySceneModel) com.threerings.export.util.b.e(layout);
                scene.init(manager);
                SceneCollisionExport.export(manager, scene, nativeDir);
                CollisionPackExport.export(folder);
                Files.deleteIfExists(staticCollision);
                count++;
            } catch (IOException failure) {
                throw new IOException(folder + ": " + failure.getMessage(), failure);
            }
        }
        System.out.println("PASS: generated exact collision for " + count + " map(s)");
    }

    /** Every map folder under a maps root, whether or not a category directory wraps it. */
    private static java.util.List<Path> mapFolders(Path root) throws IOException {
        var folders = new java.util.ArrayList<Path>();
        try (var children = Files.list(root)) {
            for (Path child : children.sorted().toList()) {
                if (!Files.isDirectory(child)) continue;
                if (Files.isRegularFile(child.resolve("native/scene.dat"))) {
                    folders.add(child);
                    continue;
                }
                try (var nested = Files.list(child)) {
                    for (Path map : nested.sorted().toList())
                        if (Files.isDirectory(map) && Files.isRegularFile(map.resolve("native/scene.dat")))
                            folders.add(map);
                }
            }
        }
        return folders;
    }

    private static ConfigManager config(Path game) throws Exception {
        Object resource =
                Class.forName("com.threerings.b.f").getConstructor(String.class).newInstance("rsrc/");
        resource.getClass()
                .getMethod("gf", String.class)
                .invoke(resource, game.resolve("rsrc").toString());
        var manager = (ConfigManager) ConfigManager.class
                .getConstructor(Class.forName("com.threerings.b.f"), com.threerings.util.R.class, String.class)
                .newInstance(resource, null, "config/");
        manager.init();
        return manager;
    }
}
