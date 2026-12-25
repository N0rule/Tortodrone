import com.threerings.config.*;
import com.threerings.math.*;
import com.threerings.tudey.config.*;
import com.threerings.tudey.data.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Read-only stock configuration oracle. Exports a server map pack, never game assets. */
public final class ScenePackExport {
    public static void main(String[] args) throws Exception {
        // Flags are stripped first, so a depth never shifts the positional arguments.
        boolean content = Arrays.asList(args).contains("--content");
        String depth = null, explicitKind = null, explicitId = null;
        var rest = new ArrayList<String>();
        for (int i = 0; i < args.length; i++)
            if (args[i].equals("--content")) continue;
            else if (args[i].equals("--kind")) {
                if (++i >= args.length) throw new IllegalArgumentException("--kind needs a scene kind");
                explicitKind = args[i];
            } else if (args[i].equals("--id")) {
                if (++i >= args.length || !args[i].matches("[1-9][0-9]{0,9}"))
                    throw new IllegalArgumentException("--id needs a positive scene id");
                explicitId = args[i];
            } else if (args[i].equals("--depth")) {
                if (++i >= args.length || !args[i].matches("[0-9]{1,4}"))
                    throw new IllegalArgumentException("--depth needs a non-negative integer");
                depth = args[i];
            } else rest.add(args[i]);
        args = rest.toArray(new String[0]);
        if (args.length != 5 && args.length != 7)
            throw new IllegalArgumentException(
                    "Usage: ScenePackExport game-directory scene-source output-directory zone-id zone-name [spawn-x spawn-y] [--depth N] [--content]");
        Path source = Path.of(args[1]), out = Path.of(args[2]);
        if (Files.exists(out)) throw new IOException("Output already exists; choose a fresh map pack directory");
        byte[] layout = Files.readAllBytes(source);
        if (layout.length > 900_000) throw new IOException("Scene is too large");
        var manager = NativeConfig.load(Path.of(args[0]));
        var scene = (TudeySceneModel) com.threerings.export.util.b.e(layout);
        scene.init(manager);
        String derivedKind = sceneKind(scene.amw());
        // Test scenes reuse a training hall's geometry: the client still receives a training
        // scene config, while the server records the explicit test kind. Renumbering is only
        // allowed for that case, so a bundled map can never be relabelled by accident.
        String kind = explicitKind == null ? derivedKind : explicitKind;
        if (!kind.equals(derivedKind) && !(kind.equals("test") && derivedKind.equals("training")))
            throw new IOException("Only a training scene can be imported as a test scene");
        if (explicitId != null) {
            int requested = Integer.parseInt(explicitId);
            if (requested != scene.sceneId && !kind.equals("test"))
                throw new IOException("Renumbering is only allowed for test scenes");
            scene.sceneId = requested;
            layout = com.threerings.export.util.b.d(scene, false);
            if (layout.length > 900_000) throw new IOException("Scene is too large");
        }
        boolean explicitSpawn = args.length == 7;
        float targetX = explicitSpawn ? Float.parseFloat(args[5]) : Float.NaN;
        float targetY = explicitSpawn ? Float.parseFloat(args[6]) : Float.NaN;
        Entrance entrance = defaultEntrance(scene, manager, explicitSpawn, targetX, targetY);
        targetX = explicitSpawn ? Float.parseFloat(args[5]) : entrance.x;
        targetY = explicitSpawn ? Float.parseFloat(args[6]) : entrance.y;
        if (!Float.isFinite(targetX) || !Float.isFinite(targetY)) throw new IOException("Invalid spawn");
        float spawnX = targetX, spawnY = targetY;
        Files.createDirectories(out);
        Files.write(out.resolve("scene.dat"), layout);
        var p = new Properties();
        p.setProperty("kind", kind);
        p.setProperty("scene-id", Integer.toString(scene.sceneId));
        p.setProperty("zone-id", args[3]);
        p.setProperty("zone-name", args[4]);
        p.setProperty("name", scene.name);
        p.setProperty("version", Integer.toString(scene.version));
        if (!(scene.amw() instanceof com.threerings.projectx.data.ProjectXSceneConfig projectConfig))
            throw new IOException("Unsupported scene configuration");
        // Authored scenes without a loading background are served by the stock client with
        // its own default image, so exporting that fallback preserves the native behavior.
        p.setProperty("image", projectConfig.QA() == null ? "default.jpg" : projectConfig.QA());
        p.setProperty("instances", "1");
        p.setProperty("spawn-rotation", Float.toString(entrance.rotation));
        p.setProperty("spawn-x", Float.toString(spawnX));
        p.setProperty("spawn-y", Float.toString(spawnY));
        p.setProperty("scene-sha256", digest(out.resolve("scene.dat")));
        // The floor's depth comes from the operator's map source, never from a guess here.
        int sceneDepth = depth == null ? 0 : Integer.parseInt(depth);
        if (depth != null) p.setProperty("depth", Integer.toString(sceneDepth));
        SceneContentExport.export(Path.of(args[0]), manager, scene, out, sceneDepth);
        SceneCollisionExport.export(manager, scene, out);
        p.setProperty("static-collision-sha256", digest(out.resolve("static-collision.properties")));
        p.setProperty("content-sha256", digest(out.resolve("content.properties")));
        var exact = org.tortodrone.core.world.MapCollision.fromProperties(out.resolve("static-collision.properties"));
        int mask = Math.round(org.tortodrone.core.world.SceneContent.DEFAULT_PLAYER_COLLISION_MASK);
        if (!exact.clear(mask, spawnX, spawnY, org.tortodrone.core.world.ScenePortals.PAWN_RADIUS))
            throw new IOException("Native or requested spawn is not clear at " + spawnX + "," + spawnY
                    + " (native entrance " + entrance.id + "); refusing an invented arrival");
        writeProperties(out.resolve("map.properties"), p);
        // Mission returns use the town's real entrance too (powered Camp 218/5158).
        // Retain the native identity for the same movement handshake as level arrivals.
        writePortals(out, digest(out.resolve("scene.dat")), entrance, scene, manager);
        System.out.println("PASS: kind=" + kind + " scene=" + scene.sceneId + " version=" + scene.version + " spawn="
                + spawnX + "," + spawnY + (" entrance=" + entrance.id + " yaw=" + entrance.rotation));
    }

    private static String sceneKind(TudeySceneConfig config) throws IOException {
        if (config instanceof com.threerings.projectx.dungeon.data.TrainingSceneConfig training
                && "training".equals(training.getType())) return "training";
        if (config instanceof com.threerings.projectx.dungeon.data.LevelSceneConfig level
                && "level".equals(level.getType())) return "level";
        if (config instanceof com.threerings.projectx.town.data.TownSceneConfig town && "town".equals(town.getType()))
            return "town";
        throw new IOException(
                "Unsupported scene configuration kind: " + config.getClass().getName());
    }

    private static Entrance defaultEntrance(
            TudeySceneModel scene, ConfigManager manager, boolean explicitSpawn, float targetX, float targetY)
            throws IOException {
        var starts = new ArrayList<TudeySceneModel.PlaceableEntry>();
        var platforms = new ArrayList<TudeySceneModel.PlaceableEntry>();
        var destinations = new ArrayList<TudeySceneModel.PlaceableEntry>();
        for (var entry : scene.cm(TudeySceneModel.PlaceableEntry.class)) {
            // The authored arrival marker is the native level start; PlaceableEntry validity is
            // true for every placeable and cannot identify an entrance on its own. Party lobbies
            // author their arrival as the elevator's start platform, and towns use portal
            // destinations selected by the operator-supplied spawn coordinate.
            String name = entry.placeable.getName();
            if ("Dynamic/Portal/Level Start".equals(name)) starts.add(entry);
            else if ("Dynamic/Elevator/Start Platform".equals(name)) platforms.add(entry);
            else if ("Dynamic/Portal/Destination".equals(name)) destinations.add(entry);
        }
        var matches = !starts.isEmpty() ? starts : !platforms.isEmpty() ? platforms : destinations;
        if (matches.isEmpty()) throw new IOException("No native level start marker");
        if (matches.size() > 1) {
            if (!explicitSpawn)
                throw new IOException("Expected exactly one native default entrance, found " + matches.size());
            // A scene may carry many entrance markers (training halls do). The authored spawn
            // coordinate selects the one the deployment actually uses; nothing is invented.
            matches.sort(java.util.Comparator.comparingDouble(entry -> {
                var p = entry.transform.tU();
                return (p.x - targetX) * (p.x - targetX) + (p.y - targetY) * (p.y - targetY);
            }));
        }
        var entry = matches.getFirst();
        var position = entry.transform.tU();
        var rotation = entry.transform.tV();
        float yaw = (float) Math.atan2(
                2f * (rotation.w * rotation.z + rotation.x * rotation.y),
                1f - 2f * (rotation.y * rotation.y + rotation.z * rotation.z));
        if (!Float.isFinite(position.x) || !Float.isFinite(position.y) || !Float.isFinite(yaw))
            throw new IOException("Invalid default entrance transform");
        return new Entrance(((Number) entry.getKey()).intValue(), position.x, position.y, yaw);
    }
    /** Every native town arrival and every Portals/Portal area, not just the default marker. */
    private static void writePortals(
            Path out, String layoutDigest, Entrance entrance, TudeySceneModel scene, ConfigManager manager)
            throws IOException {
        var p = new Properties();
        p.setProperty("format", "2");
        p.setProperty("layout-sha256", layoutDigest);
        var exact = org.tortodrone.core.world.MapCollision.fromProperties(out.resolve("static-collision.properties"));
        int mask = Math.round(org.tortodrone.core.world.SceneContent.DEFAULT_PLAYER_COLLISION_MASK);
        var entrances = new TreeMap<String, Entrance>();
        for (var entry : scene.cm(TudeySceneModel.PlaceableEntry.class)) {
            if (!entry.placeable.getName().equals("Dynamic/Portal/Destination")) continue;
            Object raw = entry.placeable.lh().get("Tag");
            if (!(raw instanceof String tag) || tag.isBlank()) continue;
            var position = entry.transform.tU();
            var rotation = entry.transform.tV();
            float yaw = (float) Math.atan2(
                    2f * (rotation.w * rotation.z + rotation.x * rotation.y),
                    1f - 2f * (rotation.y * rotation.y + rotation.z * rotation.z));
            if (!exact.clear(mask, position.x, position.y, org.tortodrone.core.world.ScenePortals.PAWN_RADIUS)) {
                System.out.println("SKIP unwalkable native portal entrance: " + tag);
                continue;
            }
            if (entrances.putIfAbsent(
                            tag, new Entrance(((Number) entry.getKey()).intValue(), position.x, position.y, yaw))
                    != null) throw new IOException("Duplicate native portal destination tag: " + tag);
        }
        if (entrances.values().stream().noneMatch(e -> e.id == entrance.id)) entrances.put("level_start", entrance);
        p.setProperty("entrances", String.join(",", entrances.keySet()));
        for (var entry : entrances.entrySet()) {
            String prefix = "entrance." + entry.getKey() + ".";
            var e = entry.getValue();
            p.setProperty(prefix + "id", Integer.toString(e.id));
            p.setProperty(prefix + "x", Float.toString(e.x));
            p.setProperty(prefix + "y", Float.toString(e.y));
            p.setProperty(prefix + "rotation", Float.toString(e.rotation));
        }
        var triggers = new TreeMap<String, String>();
        var geometry = new HashMap<String, String>();
        for (var entry : scene.cm(TudeySceneModel.AreaEntry.class)) {
            if (!entry.area.getName().equals("Portals/Portal")) continue;
            int id = ((Number) entry.getKey()).intValue();
            var args = entry.getReference().lh();
            Object sceneId = args.get("Scene ID");
            if (!(sceneId instanceof Number destination)) continue;
            Object portal = args.get("Portal");
            if (!(portal instanceof ActionConfig.TaggedPortal tagged) || tagged.tag == null || tagged.tag.isBlank())
                throw new IOException("Native portal has no arrival tag: scene=" + scene.sceneId + " area=" + id);
            triggers.put(Integer.toString(id), Integer.toString(destination.intValue()));
            geometry.put(Integer.toString(id), tagged.tag + ";" + vertices(entry.vertices));
        }
        p.setProperty("triggers", String.join(",", triggers.keySet()));
        for (var trigger : triggers.entrySet()) {
            String prefix = "trigger." + trigger.getKey() + ".";
            p.setProperty(prefix + "scene", trigger.getValue());
            String[] parts = geometry.get(trigger.getKey()).split(";", 2);
            p.setProperty(prefix + "entrance", parts[0]);
            p.setProperty(prefix + "shape", "polygon");
            p.setProperty(prefix + "vertices", parts[1]);
        }
        writeProperties(out.resolve("portals.properties"), p);
    }

    private static String vertices(TudeySceneModel.Vertex[] points) throws IOException {
        if (points == null || points.length < 3 || points.length > 4096)
            throw new IOException("Invalid native portal polygon");
        var result = new StringBuilder();
        for (var point : points) {
            if (!Float.isFinite(point.x) || !Float.isFinite(point.y))
                throw new IOException("Invalid native portal vertex");
            if (result.length() > 0) result.append(';');
            result.append(point.x).append(',').append(point.y);
        }
        return result.toString();
    }

    private record Entrance(int id, float x, float y, float rotation) {}

    static void writeProperties(Path path, Properties values) throws IOException {
        var lines = new ArrayList<String>();
        for (String key : values.stringPropertyNames()) lines.add(key + "=" + values.getProperty(key));
        Collections.sort(lines);
        Files.writeString(path, String.join("\n", lines) + "\n");
    }

    private static String digest(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
