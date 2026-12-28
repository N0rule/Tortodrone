import com.threerings.config.ConfigManager;
import com.threerings.config.ConfigReference;
import com.threerings.tudey.config.ActionConfig;
import com.threerings.tudey.config.AreaConfig;
import com.threerings.tudey.config.PlaceableConfig;
import com.threerings.tudey.config.TileConfig;
import com.threerings.tudey.data.TudeySceneModel;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Authoring tool: builds the custom open PvP arena reached from the combat lab.
 *
 * <p>The arena is generated from the stock client's configuration names. The training template
 * supplies the scene config the client expects for a test instance, while the outdoor template
 * supplies only the environmental globals (ambient, sky light, background). The platform itself
 * is open: a walled perimeter would fight the floating-platform look, so movement is bounded by
 * the missing floor tiles instead.
 *
 * <p>Every knight on this level can damage every other knight because the scene's own mechanics
 * raise {@code player.damage-mask} from the default 13 to 15. Normal weapon damage uses mask 2,
 * so it passes here while the ordinary training rules still reject it.
 */
public final class PvpArenaScene {
    private static final int SCENE_ID = 1501, LAB_SCENE_ID = 1500;
    private static final int MIN_X = -27, MAX_X = 26, MIN_Y = -19, MAX_Y = 18;
    private static final float SPAWN_X = 0.5f, SPAWN_Y = 0.5f, SPAWN_FACING = 90f;
    // The elevator sits south of the duelling floor; its arrival anchor is just north of it.
    private static final float ELEVATOR_X = 0f, ELEVATOR_Y = -16f;
    private static final float ARRIVAL_X = 0f, ARRIVAL_Y = -13f, ARRIVAL_FACING = 90f;
    // Two pads on opposite sides receive every auto-revived knight at random.
    private static final float[] PAD_X = {-22f, 21f}, PAD_Y = {2f, 2f};
    private static final float[] CRATE_X = {-24f, 24f, -24f, 24f}, CRATE_Y = {-16f, -16f, 15f, 15f};
    // A portal area carries the destination entrance name in its Portal action, and the arrival
    // marker in the destination scene carries the same name as its Tag. The area's own Tag is the
    // readable label the client shows on the minimap/prompt.
    private static final String PORTAL_ALIAS = "to_combat_lab",
            ARRIVAL_TAG = "from_combat_lab",
            LAB_ARRIVAL_TAG = "from_pvp_arena";
    private static final String FLOOR = "Clockworks/Floor, base/";
    private static final String BASE_FIRE_VIAL = "Pickup/Vial/Fire Vial";
    private static final String TRAINING_MAP = "training/advanced_training";
    private static final float PVP_DAMAGE_MASK = 15f;

    private static Method indexMethod;
    private static Method setTileMethod;
    private static ConfigManager configManager;
    private static Path projectContent;

    private PvpArenaScene() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4)
            throw new IllegalArgumentException(
                    "Usage: PvpArenaScene game-directory map-folder stock-training-scene.dat stock-outdoor-scene.dat");
        Path game = Path.of(args[0]),
                folder = Path.of(args[1]),
                trainingTemplate = Path.of(args[2]),
                outdoorTemplate = Path.of(args[3]);
        projectContent =
                folder.toAbsolutePath().normalize().getParent().getParent().getParent();
        var manager = NativeConfig.load(game);
        configManager = manager;
        var training = load(manager, trainingTemplate);
        var outdoor = load(manager, outdoorTemplate);

        var scene = new TudeySceneModel();
        scene.sceneId = SCENE_ID;
        scene.setName("PvP Arena");
        scene.version = 1;
        scene.init(manager);
        scene.a(training.amw());
        for (var global : outdoor.cm(TudeySceneModel.GlobalEntry.class)) {
            var copy = new TudeySceneModel.GlobalEntry();
            copy.sceneGlobal = global.sceneGlobal;
            scene.h(copy);
        }

        indexMethod = TudeySceneModel.class.getDeclaredMethod("I", ConfigReference.class);
        indexMethod.setAccessible(true);
        setTileMethod = TudeySceneModel.class.getDeclaredMethod("s", int.class, int.class, int.class);
        setTileMethod.setAccessible(true);

        int tiles = 0;
        for (int y = MIN_Y; y <= MAX_Y; y++)
            for (int x = MIN_X; x <= MAX_X; x++) {
                addTile(scene, x, y, tileAt(x, y), 0);
                tiles++;
            }

        var start = new TudeySceneModel.PlaceableEntry();
        start.placeable =
                new ConfigReference<PlaceableConfig>("Dynamic/Portal/Level Start", "Default Entrance", Boolean.TRUE);
        start.transform = transform(SPAWN_X, SPAWN_Y);
        placeableDefaults(start);
        scene.h(start);
        if (start.vP() <= 0) throw new IOException("Level start portal received no entry id");

        var arrival = new TudeySceneModel.PlaceableEntry();
        arrival.placeable = new ConfigReference<PlaceableConfig>("Dynamic/Portal/Destination", "Tag", ARRIVAL_TAG);
        arrival.transform = transform(ARRIVAL_X, ARRIVAL_Y);
        placeableDefaults(arrival);
        scene.h(arrival);
        if (arrival.vP() <= 0) throw new IOException("Arrival anchor received no entry id");

        var elevator = new TudeySceneModel.PlaceableEntry();
        elevator.placeable = new ConfigReference<PlaceableConfig>("Dynamic/Elevator/Haven");
        elevator.transform = transform(ELEVATOR_X, ELEVATOR_Y);
        placeableDefaults(elevator);
        scene.h(elevator);

        Portal portal = addPortal(scene, ELEVATOR_X, ELEVATOR_Y, 2.4f, 2.4f, LAB_SCENE_ID, PORTAL_ALIAS, ARRIVAL_TAG);

        Path nativeDir = folder.resolve("native");
        Files.createDirectories(nativeDir);
        byte[] layout = com.threerings.export.util.b.d(scene, false);
        Files.write(nativeDir.resolve("scene.dat"), layout);
        Files.writeString(nativeDir.resolve("bindings.json"), bindings(portal), StandardCharsets.UTF_8);
        Files.writeString(
                nativeDir.resolve("metadata.properties"), metadata(layout, nativeDir), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("map.yml"), mapYaml(), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("portals.yml"), portalsYaml(start.vP(), arrival.vP()), StandardCharsets.UTF_8);
        writeActors(folder.resolve("actors.yml"));
        Files.writeString(folder.resolve("mechanics.yml"), mechanicsYaml(), StandardCharsets.UTF_8);
        System.out.println("PASS: authored arena=" + SCENE_ID + " tiles=" + tiles + " start=" + start.vP()
                + " arrival=" + arrival.vP() + " portal=" + portal.id() + " spawn=" + SPAWN_X + "," + SPAWN_Y
                + " pads=" + PAD_X.length + " globals=" + globals(scene) + " entries="
                + scene.amA().size());
    }

    private static TudeySceneModel load(com.threerings.config.ConfigManager manager, Path file) throws Exception {
        var scene = (TudeySceneModel) com.threerings.export.util.b.e(Files.readAllBytes(file));
        scene.init(manager);
        return scene;
    }

    private static int globals(TudeySceneModel scene) {
        int n = 0;
        for (var entry : scene.amA()) if (entry instanceof TudeySceneModel.GlobalEntry) n++;
        return n;
    }

    /** A plain base floor with a trim ring, and no wall tile at the platform edge. */
    private static String tileAt(int x, int y) {
        int border = Math.min(Math.min(x - MIN_X, MAX_X - x), Math.min(y - MIN_Y, MAX_Y - y));
        if (border == 0) return FLOOR + "Trim/Trim 0" + (1 + Math.floorMod(x * 5 + y * 3, 6));
        if (border == 1) return FLOOR + "Trim/Trim In 01";
        boolean axisX = x == 0 || x == -1, axisY = y == 0 || y == -1;
        if (axisX && axisY) return FLOOR + "Floor Plates, three";
        if (axisX || axisY) return FLOOR + "Floor Plate 01";
        return FLOOR + "Base 0" + (1 + Math.floorMod(x * 31 + y * 17, 4));
    }

    private static void addTile(TudeySceneModel scene, int x, int y, String tile, int rotation) throws Exception {
        if (configManager.d(TileConfig.class, tile) == null) throw new IOException("Unknown stock tile config " + tile);
        var reference = new ConfigReference<TileConfig>(tile);
        int index = (Integer) indexMethod.invoke(scene, reference);
        var entry = (TudeySceneModel.TileEntry) setTileMethod.invoke(scene, x, y, (index << 16) | (rotation & 3));
        if (!scene.h(entry)) throw new IOException("Refused tile at " + x + "," + y + " (" + tile + ")");
    }

    /** Native placements carry identity rotation; headings are authored in the map bindings. */
    private static com.threerings.math.Transform3D transform(float x, float y) {
        return new com.threerings.math.Transform3D(
                new com.threerings.math.Vector3f(x, y, 0f), new com.threerings.math.Quaternion());
    }

    /** New entries start with unset collision caches; the client computes them on first use. */
    private static void placeableDefaults(TudeySceneModel.PlaceableEntry entry) throws Exception {
        for (String name : List.of("_collisionFlags", "clA")) {
            var field = TudeySceneModel.PlaceableEntry.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(entry, -1);
        }
    }

    private record Portal(int id, String vertices) {}

    /** Author the native portal sensor and return its scene entry id plus polygon geometry. */
    private static Portal addPortal(
            TudeySceneModel scene,
            float centerX,
            float centerY,
            float width,
            float height,
            int destination,
            String tag,
            String entrance)
            throws Exception {
        var area = new TudeySceneModel.AreaEntry();
        var tagged = new ActionConfig.TaggedPortal();
        tagged.tag = entrance;
        area.area = new ConfigReference<AreaConfig>(
                "Portals/Portal", "Scene ID", destination, "Tag", tag, "Portal", tagged);
        float halfWidth = width / 2, halfHeight = height / 2;
        area.vertices = new TudeySceneModel.Vertex[] {
            vertex(centerX - halfWidth, centerY - halfHeight),
            vertex(centerX - halfWidth, centerY + halfHeight),
            vertex(centerX + halfWidth, centerY + halfHeight),
            vertex(centerX + halfWidth, centerY - halfHeight)
        };
        if (!scene.h(area)) throw new IOException("Refused portal area");
        int id = ((Number) area.getKey()).intValue();
        String vertices = (centerX - halfWidth) + "," + (centerY + halfHeight) + ";"
                + (centerX + halfWidth) + "," + (centerY + halfHeight) + ";"
                + (centerX + halfWidth) + "," + (centerY - halfHeight) + ";"
                + (centerX - halfWidth) + "," + (centerY - halfHeight);
        return new Portal(id, vertices);
    }

    private static TudeySceneModel.Vertex vertex(float x, float y) {
        var vertex = new TudeySceneModel.Vertex();
        vertex.x = x;
        vertex.y = y;
        return vertex;
    }

    /** The two respawn pads and four breakable edge crates, all authored like training props. */
    private static List<Map<String, Object>> crates() {
        var list = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < CRATE_X.length; i++)
            list.add(fields(
                    "x",
                    CRATE_X[i],
                    "y",
                    CRATE_Y[i],
                    "is-static",
                    true,
                    "shape",
                    "Rectangle",
                    "width",
                    1f,
                    "height",
                    1f,
                    "bounds-min-x",
                    -.5f,
                    "bounds-min-y",
                    -.5f,
                    "bounds-max-x",
                    .5f,
                    "bounds-max-y",
                    .5f,
                    "block-damage",
                    true,
                    "collision-flags",
                    1,
                    "collision-mask",
                    0,
                    "damage-action",
                    "destroy",
                    "damage-mask",
                    3,
                    "facing",
                    -90f,
                    "tags",
                    ""));
        return list;
    }

    private static List<Map<String, Object>> pads() {
        var list = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < PAD_X.length; i++)
            list.add(fields(
                    "x",
                    PAD_X[i],
                    "y",
                    PAD_Y[i],
                    "is-static",
                    true,
                    "shape",
                    "Rectangle",
                    "width",
                    1f,
                    "height",
                    1f,
                    "bounds-min-x",
                    -.5f,
                    "bounds-min-y",
                    -.5f,
                    "bounds-max-x",
                    .5f,
                    "bounds-max-y",
                    .5f,
                    "collision-flags",
                    0,
                    "facing",
                    i == 0 ? 90f : -90f,
                    "delay",
                    5000,
                    "warning",
                    0,
                    "tags",
                    "pvp-spawn",
                    "child.shape",
                    "Circle",
                    "child.radius",
                    .4f,
                    "child.bounds-min-x",
                    -.4f,
                    "child.bounds-min-y",
                    -.4f,
                    "child.bounds-max-x",
                    .4f,
                    "child.bounds-max-y",
                    .4f,
                    "child.collision-flags",
                    16,
                    "child.is-static",
                    true,
                    "child.pickup-item",
                    "Pickup/Vial/Fire Vial",
                    "child.pickup-transient",
                    true,
                    "child.vacuum-expansion",
                    .6f,
                    "child.vacuum-speed",
                    8f,
                    "child.tags",
                    ""));
        return list;
    }

    private static String bindings(Portal portal) throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        var fields = new LinkedHashMap<String, Object>();
        var types = new LinkedHashMap<String, Object>();
        int index = 0;
        for (var pad : pads())
            addBinding(
                    actors,
                    fields,
                    types,
                    "pvp_respawn_pad_" + index++,
                    "Dynamic/Misc/Respawn Pad",
                    "Generator",
                    "com.threerings.projectx.dungeon.data.actor.Generator",
                    rectangle(1, 1),
                    pad,
                    extras(
                            "config.argument.Actor", "model|" + MODEL_FIRE_VIAL,
                            "config.argument.Damage",
                                    "data|{\"arguments\":{\"value\":{\"type\":\"null\"}},\"name\":\"content-argument\"}",
                            "config.argument.Delay", "int|5000",
                            "config.argument.Warning", "int|0",
                            "child.config", MODEL_FIRE_VIAL,
                            "child.kind", "Pickup",
                            "child.native-type", "com.threerings.projectx.dungeon.data.actor.Pickup",
                            "child.source-shape", circle(.4f)));
        index = 0;
        for (var crate : crates())
            addBinding(
                    actors,
                    fields,
                    types,
                    "pvp_edge_crate_" + index++,
                    "Block/Breakable/Haven",
                    "Block",
                    "com.threerings.projectx.dungeon.data.actor.Block",
                    rectangle(1, 1),
                    crate,
                    extras());
        var root = new LinkedHashMap<String, Object>();
        root.put("actorAliases", Map.of());
        root.put("actorDefaults", Map.of());
        root.put("actorFields", fields);
        root.put("actorTypes", types);
        root.put("actors", actors);
        root.put("npcs", Map.of());
        root.put("portalAliases", Map.of(PORTAL_ALIAS, Integer.toString(portal.id())));
        root.put(
                "portals",
                Map.of(Integer.toString(portal.id()), Map.of("shape", "polygon", "vertices", portal.vertices())));
        root.put("entranceAngles", Map.of());
        root.put("mechanicFields", List.of("player.damage-mask"));
        root.put("mechanics", mechanicsRows());
        root.put("shared", List.of("combat", "statuses"));
        root.put("testScene", true);
        return org.tortodrone.core.Json.stringify(root) + "\n";
    }

    private static void addBinding(
            Map<String, Object> actors,
            Map<String, Object> fields,
            Map<String, Object> types,
            String id,
            String config,
            String kind,
            String nativeType,
            String shape,
            Map<String, Object> values,
            Map<String, Object> fixed) {
        var binding = new LinkedHashMap<String, Object>();
        binding.put("config", config);
        binding.put("handler-index", "0");
        binding.put("kind", kind);
        binding.put("native-type", nativeType);
        binding.put("source-key", id);
        binding.put("source-shape", shape);
        binding.put("rotation", "-1.5707964");
        binding.putAll(fixed);
        actors.put(id, binding);
        fields.put(id, new ArrayList<>(values.keySet()));
        var schema = new LinkedHashMap<String, Object>();
        for (var field : values.entrySet())
            schema.put(
                    field.getKey(),
                    field.getValue() instanceof Number
                            ? "number"
                            : field.getValue() instanceof Boolean ? "boolean" : "text");
        types.put(id, schema);
    }

    /** Copy the stock base Fire Vial row used by both respawn pads. */
    private static Map<String, Object> mechanicsRows() throws IOException {
        Path file = projectContent.resolve("maps").resolve(TRAINING_MAP).resolve("native/bindings.json");
        var bindings = org.tortodrone.core.Yaml.map(
                org.tortodrone.core.Json.parseCatalog(Files.readString(file)), "bindings " + TRAINING_MAP);
        var source = org.tortodrone.core.Yaml.map(bindings.get("mechanics"), "mechanics");
        String index = null;
        for (var entry : source.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("item.") && key.endsWith(".config") && BASE_FIRE_VIAL.equals(entry.getValue())) {
                index = key.split("\\.")[1];
                break;
            }
        }
        if (index == null) throw new IOException("No stock item row for " + BASE_FIRE_VIAL);
        var rows = new LinkedHashMap<String, Object>();
        for (var entry : source.entrySet())
            if (entry.getKey().startsWith("item." + index + ".")) rows.put(entry.getKey(), entry.getValue());
        rows.put("items", index);
        return rows;
    }

    private static void writeActors(Path file) throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        int index = 0;
        for (var pad : pads()) actors.put("pvp_respawn_pad_" + index++, pad);
        index = 0;
        for (var crate : crates()) actors.put("pvp_edge_crate_" + index++, crate);
        var root = new LinkedHashMap<String, Object>();
        root.put("actors", actors);
        Files.deleteIfExists(file);
        org.tortodrone.core.Yaml.write(file, root);
    }

    private static String mechanicsYaml() {
        return "properties:\n" + "  player.damage-mask: " + (int) PVP_DAMAGE_MASK + "\n";
    }

    private static String metadata(byte[] layout, Path nativeDir) throws Exception {
        var values = new TreeMap<String, String>();
        values.put("kind", "test");
        values.put("scene-id", Integer.toString(SCENE_ID));
        values.put("zone-id", "1");
        values.put("zone-name", "%town\\:m.haven");
        values.put("name", "PvP Arena");
        values.put("version", "1");
        values.put("image", "traininghall.jpg");
        values.put("instances", "1");
        values.put("sha256.scene.dat", sha256(layout));
        values.put("sha256.bindings.json", sha256(Files.readAllBytes(nativeDir.resolve("bindings.json"))));
        var text = new StringBuilder();
        values.forEach(
                (key, value) -> text.append(key).append('=').append(value).append('\n'));
        return text.toString();
    }

    private static String mapYaml() {
        return "id: " + SCENE_ID + "\n"
                + "name: PvP Arena\n"
                + "type: test\n"
                + "zone: haven\n"
                + "defaultSpawn: level_start\n"
                + "instances: 1\n";
    }

    private static String portalsYaml(int startId, int arrivalId) {
        return "entrances:\n"
                + "  level_start:\n"
                + "    id: " + startId + "\n"
                + "    facing: " + (int) SPAWN_FACING + "\n"
                + "    x: " + SPAWN_X + "\n"
                + "    y: " + SPAWN_Y + "\n"
                + "  " + ARRIVAL_TAG + ":\n"
                + "    id: " + arrivalId + "\n"
                + "    facing: " + (int) ARRIVAL_FACING + "\n"
                + "    x: " + ARRIVAL_X + "\n"
                + "    y: " + ARRIVAL_Y + "\n"
                + "portals:\n"
                + "  " + PORTAL_ALIAS + ":\n"
                + "    destination: combat_lab\n"
                + "    entrance: " + LAB_ARRIVAL_TAG + "\n";
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    /** Insertion-ordered field map; {@link Map#of} has no stable order. */
    private static Map<String, Object> fields(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (int index = 0; index < pairs.length; index += 2) values.put((String) pairs[index], pairs[index + 1]);
        return values;
    }

    private static Map<String, Object> extras(Object... pairs) {
        return fields(pairs);
    }

    /** Stock {@code ConfigReference} spelling for the respawn pad's spawned vial. */
    private static final String MODEL_FIRE_VIAL = "{\"arguments\":{},\"name\":\"Item/Pickups/Vial/Fire Vial\"}";

    /** The stock native shape model for an axis-aligned box actor. */
    private static String rectangle(float width, float height) {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Rectangle\","
                + "\"fields\":[{\"fieldType\":\"float\",\"name\":\"width\",\"value\":{\"type\":\"float\",\"value\":"
                + width
                + "}},{\"fieldType\":\"float\",\"name\":\"height\",\"value\":{\"type\":\"float\",\"value\":"
                + height
                + "}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    /** The stock native shape model for a round spawned pickup. */
    private static String circle(float radius) {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Circle\","
                + "\"fields\":[{\"fieldType\":\"float\",\"name\":\"radius\",\"value\":{\"type\":\"float\",\"value\":"
                + radius
                + "}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }
}
