import com.threerings.config.ConfigReference;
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
 * Authoring tool: builds the custom combat-lab test arena from scratch.
 *
 * <p>The scene is generated, never copied: the only stock inputs are the client's configuration
 * names (tiles, placeables, scene globals, station actors) and a stock training scene used as the
 * environment and scene-config template. Geometry, station placement, entry IDs, spawn and every
 * map file are produced here so the result stays reproducible and obviously hand-built.
 *
 * <p>The arena also carries the town stations the graphical regression drives (alchemy crafter,
 * sprite catalogue crafter, supply depot and auction house) in a row of their own. They are
 * ordinary map actors, so every station case runs on this one map instead of travelling to Haven.
 */
public final class TestArenaScene {
    private static final int SCENE_ID = 1500;
    private static final int MIN_X = -24, MAX_X = 23, MIN_Y = -16, MAX_Y = 15;
    // Centre of the arena, so the perimeter wall stays out of the opening shot and the knight has
    // room to move in every direction. Tile (0,-1) is a centre-cross plate, one step off the exact
    // four-tile corner.
    private static final float SPAWN_X = 0.5f, SPAWN_Y = -0.5f, SPAWN_FACING = 90f;
    // Station row north of the spawn, spaced so each shop's collision circle stays clear.
    private static final float STATION_Y = 10.5f;
    private static final float[] STATION_X = {-10f, -5f, 0f, 5f, 10f};
    private static final String FLOOR = "Clockworks/Floor, base/";
    private static final String WALL = "Clockworks/Wall/Blue panel x1 0";
    private static final String[] WALL_VARIANTS = {"1", "2", "3", "4"};

    private static Method indexMethod;
    private static Method setTileMethod;

    private TestArenaScene() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3)
            throw new IllegalArgumentException(
                    "Usage: TestArenaScene game-directory map-folder stock-training-scene.dat");
        Path game = Path.of(args[0]), folder = Path.of(args[1]), template = Path.of(args[2]);
        var manager = NativeConfig.load(game);
        var stock = (TudeySceneModel) com.threerings.export.util.b.e(Files.readAllBytes(template));
        stock.init(manager);

        var scene = new TudeySceneModel();
        scene.sceneId = SCENE_ID;
        scene.setName("Combat Lab");
        scene.version = 1;
        scene.init(manager);
        scene.a(stock.amw());
        for (var global : stock.cm(TudeySceneModel.GlobalEntry.class)) {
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
                var tile = tileAt(x, y);
                if (tile == null) continue;
                addTile(scene, x, y, tile, 0);
                tiles++;
            }

        var start = new TudeySceneModel.PlaceableEntry();
        start.placeable =
                new ConfigReference<PlaceableConfig>("Dynamic/Portal/Level Start", "Default Entrance", Boolean.TRUE);
        start.transform = new com.threerings.math.Transform3D(
                new com.threerings.math.Vector3f(SPAWN_X, SPAWN_Y, 0f), new com.threerings.math.Quaternion());
        placeableDefaults(start);
        scene.h(start);
        if (start.vP() <= 0) throw new IOException("Level start portal received no entry id");

        Path nativeDir = folder.resolve("native");
        Files.createDirectories(nativeDir);
        Files.createDirectories(folder.resolve("npcs"));
        byte[] layout = com.threerings.export.util.b.d(scene, false);
        Files.write(nativeDir.resolve("scene.dat"), layout);
        Files.writeString(nativeDir.resolve("bindings.json"), bindings(), StandardCharsets.UTF_8);
        Files.writeString(
                nativeDir.resolve("metadata.properties"), metadata(layout, nativeDir), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("map.yml"), mapYaml(), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("portals.yml"), portalsYaml(start.vP()), StandardCharsets.UTF_8);
        writeActors(folder.resolve("actors.yml"));
        System.out.println("PASS: authored scene=" + SCENE_ID + " tiles=" + tiles + " start=" + start.vP()
                + " spawn=" + SPAWN_X + "," + SPAWN_Y + " stations="
                + stations().size() + " globals="
                + globals(scene) + " entries=" + scene.amA().size());
    }

    private static int globals(TudeySceneModel scene) {
        int n = 0;
        for (var entry : scene.amA()) if (entry instanceof TudeySceneModel.GlobalEntry) n++;
        return n;
    }

    /** Deterministic arena pattern: walled perimeter, trim border, base field and a centre cross. */
    private static String tileAt(int x, int y) {
        if (x == MIN_X || x == MAX_X || y == MIN_Y || y == MAX_Y)
            return WALL + WALL_VARIANTS[Math.floorMod(x * 7 + y * 13, WALL_VARIANTS.length)];
        int border = Math.min(Math.min(x - MIN_X, MAX_X - x), Math.min(y - MIN_Y, MAX_Y - y));
        if (border == 1) return FLOOR + "Trim/Trim 0" + (1 + Math.floorMod(x * 5 + y * 3, 6));
        boolean axisX = x == -1 || x == 0, axisY = y == -1 || y == 0;
        if (axisX && axisY) return FLOOR + "Floor Plates, three";
        if (axisX || axisY) return FLOOR + "Floor Plate 01";
        return FLOOR + "Base 0" + (1 + Math.floorMod(x * 31 + y * 17, 4));
    }

    private static void addTile(TudeySceneModel scene, int x, int y, String tile, int rotation) throws Exception {
        var reference = new ConfigReference<TileConfig>(tile);
        int index = (Integer) indexMethod.invoke(scene, reference);
        var entry = (TudeySceneModel.TileEntry) setTileMethod.invoke(scene, x, y, (index << 16) | (rotation & 3));
        if (!scene.h(entry)) throw new IOException("Refused tile at " + x + "," + y + " (" + tile + ")");
    }

    /** New entries start with unset collision caches; the client computes them on first use. */
    private static void placeableDefaults(TudeySceneModel.PlaceableEntry entry) throws Exception {
        for (String name : List.of("_collisionFlags", "clA")) {
            var field = TudeySceneModel.PlaceableEntry.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(entry, -1);
        }
    }

    /** One placed station actor: stock station config plus the fields the server content needs. */
    private record Station(
            String id,
            String config,
            String kind,
            String nativeType,
            int handlerIndex,
            String shape,
            Map<String, Object> fields) {}

    private static List<Station> stations() {
        var list = new ArrayList<Station>();
        list.add(station(
                "gftest_catalog_crafter",
                0,
                "Shop/Haven/Alchemy, Battle Sprites",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCatalogCrafter",
                "Shop/Haven/Alchemy, Battle Sprites",
                "Shop/Haven/Alchemy Machine",
                STATION_X[0],
                1f,
                6f,
                "ui/minimap/vendor_alchemy.png",
                circle(1f)));
        list.add(station(
                "gftest_crafter",
                0,
                "Shop/Haven/Alchemy",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCrafter",
                "Shop/Haven/Alchemy",
                "Shop/Haven/Alchemy Machine",
                STATION_X[1],
                1f,
                6f,
                "ui/minimap/vendor_alchemy.png",
                circle(1f)));
        list.add(station(
                "gftest_depot",
                0,
                "Shop/Haven/Exchange",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenDepot",
                "Shop/Haven/Exchange",
                "Shop/Haven/Energy Depot",
                STATION_X[2],
                1f,
                .66f,
                "ui/minimap/vendor_energy.png",
                circle(1f)));
        list.add(station(
                "gftest_quartermaster",
                0,
                "Shop/Haven/Spiral Quartermaster",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenDepot",
                "Shop/Haven/Spiral Quartermaster",
                "Shop/Haven/Spiral Quartermaster",
                STATION_X[3],
                .6f,
                .66f,
                "ui/minimap/vendor_depot.png",
                circle(.6f)));
        list.add(station(
                "gftest_auction",
                -4,
                "Dynamic/Misc/Interact Node/Base",
                "Original",
                "com.threerings.tudey.data.actor.Actor",
                "OpenAuction",
                "scene.1.placed.3733",
                "Shop/Haven/Auction House",
                STATION_X[4],
                1f,
                .66f,
                null,
                auctionArea()));
        return list;
    }

    private static Station station(
            String id,
            int handlerIndex,
            String config,
            String kind,
            String nativeType,
            String townKind,
            String townStation,
            String description,
            float x,
            float radius,
            float speed,
            String minimapIcon,
            String shape) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("x", x);
        fields.put("y", STATION_Y);
        // Haven shops face south toward the public walkway, which is also the spawn side here.
        fields.put("facing", -90);
        fields.put("is-static", false);
        fields.put("shape", "Circle");
        fields.put("radius", radius);
        fields.put("bounds-min-x", -radius);
        fields.put("bounds-max-x", radius);
        fields.put("bounds-min-y", -radius);
        fields.put("bounds-max-y", radius);
        fields.put("collision-flags", 8);
        fields.put("description", description);
        fields.put("interaction-offset-x", .7);
        fields.put("interaction-offset-y", 0);
        fields.put("interaction-radius", .4);
        fields.put("town-kind", townKind);
        fields.put("town-station", townStation);
        fields.put("speed", speed);
        fields.put("tags", "");
        if (minimapIcon != null) fields.put("minimap-icon", minimapIcon);
        return new Station(id, config, kind, nativeType, handlerIndex, shape, fields);
    }

    /** The stock native shape model for a round station body. */
    private static String circle(float radius) {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Circle\","
                + "\"fields\":[{\"fieldType\":\"float\",\"name\":\"radius\",\"value\":{\"type\":\"float\",\"value\":"
                + radius
                + "}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    /** The stock auction node's interaction capsule, extending south from its placement. */
    private static String auctionArea() {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Transformed\","
                + "\"fields\":[{\"fieldType\":\"com.threerings.tudey.shape.config.ShapeConfig\",\"name\":\"shape\","
                + "\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Capsule\",\"fields\":["
                + "{\"fieldType\":\"float\",\"name\":\"radius\",\"value\":{\"type\":\"float\",\"value\":3.0}},"
                + "{\"fieldType\":\"float\",\"name\":\"length\",\"value\":{\"type\":\"float\",\"value\":3.5}}],"
                + "\"type\":\"object\"}},{\"fieldType\":\"com.threerings.math.Transform2D\",\"name\":\"transform\","
                + "\"value\":{\"class\":\"com.threerings.math.Transform2D\",\"fields\":["
                + "{\"fieldType\":\"int\",\"name\":\"_type\",\"value\":1},"
                + "{\"fieldType\":\"com.threerings.math.Vector2f\",\"name\":\"_translation\",\"value\":{"
                + "\"class\":\"com.threerings.math.Vector2f\",\"fields\":["
                + "{\"fieldType\":\"float\",\"name\":\"x\",\"value\":{\"type\":\"float\",\"value\":0.0}},"
                + "{\"fieldType\":\"float\",\"name\":\"y\",\"value\":{\"type\":\"float\",\"value\":-4.5}}],"
                + "\"type\":\"object\"}},{\"fieldType\":\"float\",\"name\":\"_rotation\",\"value\":{\"type\":\"float\","
                + "\"value\":0.0}},{\"fieldType\":\"float\",\"name\":\"_scale\",\"value\":{\"type\":\"float\","
                + "\"value\":1.0}},{\"fieldType\":\"com.threerings.math.Matrix3f\",\"name\":\"_matrix\","
                + "\"value\":{\"type\":\"null\"}}],\"type\":\"object\"}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    private static String bindings() throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        var fields = new LinkedHashMap<String, Object>();
        var types = new LinkedHashMap<String, Object>();
        for (var station : stations()) {
            var fixed = new LinkedHashMap<String, Object>();
            fixed.put("config", station.config());
            fixed.put("handler-index", Integer.toString(station.handlerIndex()));
            fixed.put("kind", station.kind());
            fixed.put("native-type", station.nativeType());
            fixed.put("source-key", station.id());
            fixed.put("source-shape", station.shape());
            actors.put(station.id(), fixed);
            fields.put(station.id(), new ArrayList<>(station.fields().keySet()));
            var schema = new LinkedHashMap<String, Object>();
            for (var field : station.fields().entrySet())
                schema.put(
                        field.getKey(),
                        field.getValue() instanceof Number
                                ? "number"
                                : field.getValue() instanceof Boolean ? "boolean" : "text");
            types.put(station.id(), schema);
        }
        var root = new LinkedHashMap<String, Object>();
        root.put("actorAliases", Map.of());
        root.put("actorDefaults", Map.of());
        root.put("actorFields", fields);
        root.put("actorTypes", types);
        root.put("actors", actors);
        root.put("npcs", Map.of());
        root.put("portalAliases", Map.of());
        root.put("portals", Map.of());
        root.put("entranceAngles", Map.of());
        root.put("mechanicFields", List.of());
        root.put("mechanics", Map.of());
        // The arena uses the same practice rules as a training hall, so it opts into the
        // shared combat table (player base health, masks, gear, monster impulse levels) and the
        // native status defaults. Without these a hand-authored map would fall back to 1 HP.
        root.put("shared", List.of("combat", "statuses"));
        root.put("testScene", true);
        return org.tortodrone.core.Json.stringify(root) + "\n";
    }

    private static void writeActors(Path file) throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        for (var station : stations()) actors.put(station.id(), station.fields());
        var root = new LinkedHashMap<String, Object>();
        root.put("actors", actors);
        Files.deleteIfExists(file);
        org.tortodrone.core.Yaml.write(file, root);
    }

    private static String metadata(byte[] layout, Path nativeDir) throws Exception {
        var values = new TreeMap<String, String>();
        values.put("kind", "test");
        values.put("scene-id", Integer.toString(SCENE_ID));
        values.put("zone-id", "1");
        values.put("zone-name", "%town\\:m.haven");
        values.put("name", "Combat Lab");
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
                + "name: GFTEST Combat Lab\n"
                + "type: test\n"
                + "zone: haven\n"
                + "defaultSpawn: level_start\n"
                + "instances: 1\n";
    }

    private static String portalsYaml(int startId) {
        return "entrances:\n"
                + "  level_start:\n"
                + "    id: " + startId + "\n"
                + "    facing: " + (int) SPAWN_FACING + "\n"
                + "    x: " + SPAWN_X + "\n"
                + "    y: " + SPAWN_Y + "\n"
                + "portals: {}\n";
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
