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
 * names (tiles, placeables, scene globals, station actors, monster types) and a stock training
 * scene used as the environment and scene-config template. Geometry, station placement, dummy
 * placement, entry IDs, spawn and every map file are produced here so the result stays
 * reproducible and obviously hand-built.
 *
 * <p>The arena carries every town station kind the graphical regression drives, in two rows of
 * ordinary map actors, so a station case runs on this one map instead of travelling to Haven. A
 * row of passive catalogue monsters gives a manual tester something to hit: they have no
 * acquire-distance, so the engine never starts a pursuit and each one stays where it is placed.
 */
public final class TestArenaScene {
    private static final int SCENE_ID = 1500;
    private static final int MIN_X = -24, MAX_X = 23, MIN_Y = -16, MAX_Y = 15;
    // Centre of the arena, so the perimeter wall stays out of the opening shot and the knight has
    // room to move in every direction. Tile (0,-1) is a centre-cross plate, one step off the exact
    // four-tile corner.
    private static final float SPAWN_X = 0.5f, SPAWN_Y = -0.5f, SPAWN_FACING = 90f;
    // Two service rows: the walking-side stations open a modal town dialog, the far row carries
    // the crafting and service counters. Six bodies on the north row leave a three-unit staging
    // gap between neighbours; the south row spaces five bodies six units apart.
    private static final float NORTH_Y = 11f, SOUTH_Y = -12f;
    private static final float[] NORTH_X = {-15f, -9f, -3f, 3f, 9f, 15f};
    private static final float[] SOUTH_X = {-12f, -6f, 0f, 6f, 12f};
    // Four passive catalogue bodies on the north side of the centre cross. They sit off the x=0
    // corridor and away from every station approach, so a manual tester can reach them but they
    // never block a run. The endurance body further north takes a long sweep without dying.
    private static final float DUMMY_Y = 3f;
    private static final float[] DUMMY_X = {-9f, -3f, 3f, 9f};
    private static final float DUMMY_HEALTH = 2000f;
    private static final float ENDURANCE_X = 0f, ENDURANCE_Y = 7f, ENDURANCE_HEALTH = 50000f;
    // Pads and the mechanics corner occupy the side lanes, clear of both station rows:
    // west service lane, east service lane, then the door and its button south of the dummies.
    private static final float HEAL_PAD_X = -18f, HEAL_PAD_Y = 3f;
    private static final float RESPAWN_PAD_X = -18f, RESPAWN_PAD_Y = -6f;
    private static final float DAMAGE_PAD_X = 18f, DAMAGE_PAD_Y = 3f;
    private static final float DOOR_X = 18f, DOOR_Y = -3f, BUTTON_X = 18f, BUTTON_Y = -8f;
    private static final float CRATE_X = 15f, CRATE_Y = -6f;
    // A native Switch delta carries its scene-entry key as an int, just like a stock placed
    // switch, so the authored button uses a numeric source-key instead of its readable id.
    private static final String BUTTON_ENTRY = "9001";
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
                + stations().size() + " dummies="
                + monsters().size() + " globals="
                + globals(scene) + " entries=" + scene.amA().size());
    }

    private static int globals(TudeySceneModel scene) {
        int n = 0;
        for (var entry : scene.amA()) if (entry instanceof TudeySceneModel.GlobalEntry) n++;
        return n;
    }

    /**
     * Deterministic arena pattern: walled perimeter, trim border, a two-tile centre cross, a
     * two-tile promenade under each station row and a small pad under every dummy. Everything
     * else is plain base floor, so the eye reads the walking lanes without tile noise.
     */
    private static String tileAt(int x, int y) {
        if (x == MIN_X || x == MAX_X || y == MIN_Y || y == MAX_Y)
            return WALL + WALL_VARIANTS[Math.floorMod(x * 7 + y * 13, WALL_VARIANTS.length)];
        int border = Math.min(Math.min(x - MIN_X, MAX_X - x), Math.min(y - MIN_Y, MAX_Y - y));
        if (border == 1) return FLOOR + "Trim/Trim 0" + (1 + Math.floorMod(x * 5 + y * 3, 6));
        boolean axisX = x == -1 || x == 0, axisY = y == -1 || y == 0;
        if (axisX && axisY) return FLOOR + "Floor Plates, three";
        if (axisX || axisY) return FLOOR + "Floor Plate 01";
        if ((y == NORTH_Y || y == NORTH_Y + 1) && Math.abs(x) <= 16) return FLOOR + "Floor Plate 01";
        if ((y == SOUTH_Y || y == SOUTH_Y - 1) && Math.abs(x) <= 14) return FLOOR + "Floor Plate 01";
        for (float dummy : DUMMY_X)
            if (Math.abs(x - dummy) <= 1 && Math.abs(y - DUMMY_Y) <= 1) return FLOOR + "Floor Plate 01";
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
            String nativeKind,
            String nativeType,
            int handlerIndex,
            String shape,
            Float rotation,
            Map<String, Object> fields) {}

    private static List<Station> stations() {
        var list = new ArrayList<Station>();
        // North row: everything a player reaches from the walking side of Haven.
        list.add(circleStation(
                "gftest_shop",
                "Shop/Haven/Swords",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenShop",
                "Shop/Haven/Swords",
                "Shop/Haven/Swords",
                "ui/minimap/vendor_weapons.png",
                NORTH_X[1],
                NORTH_Y,
                1f,
                .66f));
        list.add(circleStation(
                "gftest_harness",
                "Shop/Haven/Harness Installer",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenHarnessInstaller",
                "Shop/Haven/Harness Installer",
                "Shop/Lab/Sprite Harnesses",
                "ui/minimap/vendor_traininghall.png",
                NORTH_X[2],
                NORTH_Y,
                .6f,
                .66f));
        list.add(circleStation(
                "gftest_depot",
                "Shop/Haven/Exchange",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenDepot",
                "Shop/Haven/Exchange",
                "Shop/Haven/Energy Depot",
                "ui/minimap/supply_depot.png",
                NORTH_X[3],
                NORTH_Y,
                1f,
                .66f));
        list.add(interactStation(
                "gftest_arsenal",
                "OpenArsenal",
                "scene.294.placed.1955",
                "Dungeon/Arsenal",
                NORTH_X[0],
                NORTH_Y,
                arsenalArea(),
                0f,
                extras("arsenal-zone", true, "interaction-area", true)));
        list.add(circleNodeStation(
                "gftest_auction",
                "OpenAuction",
                "scene.1.placed.3733",
                "Shop/Haven/Auction House",
                "ui/minimap/vendor_auction.png",
                NORTH_X[5],
                NORTH_Y,
                1f,
                .66f));
        list.add(circleStation(
                "gftest_accessorizer",
                "Shop/Haven/Parts/Accessorizer, Idle",
                "Stranger",
                "com.threerings.projectx.data.actor.Stranger",
                "OpenAccessorizer",
                "Shop/Haven/Parts/Accessorizer, Idle",
                "Shop/Haven/Accessorizer",
                "ui/minimap/vendor_bechamel.png",
                NORTH_X[4],
                NORTH_Y,
                .45f,
                .66f));
        // South row: smiths and machines, matching their Haven placement around the plaza.
        list.add(circleStation(
                "gftest_unbinder",
                "Character/NPC/Haven/Services/Punch and Vice/Vice",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenUnbinder",
                "Character/NPC/Haven/Services/Punch and Vice/Vice",
                "Shop/Haven/Vice",
                "ui/minimap/vendor_wrench.png",
                SOUTH_X[0],
                SOUTH_Y,
                .75f,
                0f));
        list.add(circleStation(
                "gftest_variant_maker",
                "Character/NPC/Haven/Services/Punch and Vice/Punch",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenVariantMaker",
                "Character/NPC/Haven/Services/Punch and Vice/Punch",
                "Shop/Haven/Punch",
                "ui/minimap/vendor_anvil.png",
                SOUTH_X[1],
                SOUTH_Y,
                .75f,
                0f));
        list.add(circleStation(
                "gftest_crafter",
                "Shop/Haven/Alchemy",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCrafter",
                "Shop/Haven/Alchemy",
                "Shop/Haven/Alchemy Machine",
                "ui/minimap/vendor_alchemy.png",
                SOUTH_X[2],
                SOUTH_Y,
                1f,
                6f));
        list.add(circleStation(
                "gftest_catalog_crafter",
                "Shop/Haven/Alchemy, Battle Sprites",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCatalogCrafter",
                "Shop/Haven/Alchemy, Battle Sprites",
                "Shop/Haven/Alchemy Machine",
                "ui/minimap/vendor_alchemy.png",
                SOUTH_X[3],
                SOUTH_Y,
                1f,
                6f));
        list.add(circleStation(
                "gftest_guild_crafter",
                "Shop/Haven/Alchemy, Hunter's Lodge",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenGuildCatalogCrafter",
                "Shop/Haven/Alchemy, Hunter's Lodge",
                "Shop/Guild Hall/Hunter Alchemy Machine",
                "ui/minimap/vendor_alchemy.png",
                SOUTH_X[4],
                SOUTH_Y,
                1f,
                6f));
        return list;
    }

    /** A round station body facing south, exactly like the Haven vendor placement. */
    private static Station circleStation(
            String id,
            String config,
            String nativeKind,
            String nativeType,
            String townKind,
            String townStation,
            String description,
            String minimapIcon,
            float x,
            float y,
            float radius,
            float speed) {
        var fields = stationFields(x, y, radius, speed, description, minimapIcon);
        fields.put("facing", -90);
        fields.put("town-kind", townKind);
        fields.put("town-station", townStation);
        return new Station(id, config, nativeKind, nativeType, 0, circle(radius), null, fields);
    }

    /**
     * A stock interact node whose interaction area is its own native shape (the Arsenal zone and
     * the auction capsule). The node keeps the stock heading and never gets a facing override, so
     * its collision and prompt area stay where the native placement put them. Like the stock
     * binding it carries no circle body: the source shape is the only collision.
     */
    private static Station interactStation(
            String id,
            String townKind,
            String townStation,
            String description,
            float x,
            float y,
            String shape,
            float rotation,
            Map<String, Object> extra) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("x", x);
        fields.put("y", y);
        fields.put("collision-flags", 0);
        fields.put("description", description);
        fields.put("interaction-offset-x", .7);
        fields.put("interaction-offset-y", 0);
        fields.put("interaction-radius", .4);
        fields.put("town-kind", townKind);
        fields.put("town-station", townStation);
        fields.putAll(extra);
        return new Station(
                id,
                "Dynamic/Misc/Interact Node/Base",
                "Original",
                "com.threerings.tudey.data.actor.Actor",
                -4,
                shape,
                rotation,
                fields);
    }

    /**
     * The same native interact node as the Arsenal, but with an ordinary round footprint. The
     * stock auction node's plaza capsule exists so a Haven counter keeps the player outside; in
     * this open arena a circle gives the stock client the same prompt and the server the same
     * OpenAuction command without a several-unit blind zone around the node.
     */
    private static Station circleNodeStation(
            String id,
            String townKind,
            String townStation,
            String description,
            String minimapIcon,
            float x,
            float y,
            float radius,
            float speed) {
        var fields = stationFields(x, y, radius, speed, description, minimapIcon);
        fields.put("facing", -90);
        fields.put("town-kind", townKind);
        fields.put("town-station", townStation);
        return new Station(
                id,
                "Dynamic/Misc/Interact Node/Base",
                "Original",
                "com.threerings.tudey.data.actor.Actor",
                -4,
                circle(radius),
                null,
                fields);
    }

    /** Insertion-ordered extras; {@link Map#of} randomises its iteration order per JVM. */
    private static Map<String, Object> extras(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (int index = 0; index < pairs.length; index += 2) values.put((String) pairs[index], pairs[index + 1]);
        return values;
    }

    private static Map<String, Object> stationFields(
            float x, float y, float radius, float speed, String description, String minimapIcon) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("x", x);
        fields.put("y", y);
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
        fields.put("speed", speed);
        fields.put("tags", "");
        if (minimapIcon != null) fields.put("minimap-icon", minimapIcon);
        return fields;
    }

    /** One placed dummy monster: catalogue type id, stock actor config, placement and health. */
    private record Monster(String id, String type, String config, float radius, float x, float y, float health) {}

    private static List<Monster> monsters() {
        return List.of(
                new Monster(
                        "gftest_dummy_jelly",
                        "royal_jelly",
                        "Character/NPC/Monster/Boss/Royal Jelly (v2)/Royal Jelly (Stage 3)",
                        1.5f,
                        DUMMY_X[0],
                        DUMMY_Y,
                        DUMMY_HEALTH),
                new Monster(
                        "gftest_dummy_soldier",
                        "almirian_crusader",
                        "Character/NPC/Monster/Undead/Soldier/Soldier of Almire/Soldier of Almire",
                        .667f,
                        DUMMY_X[1],
                        DUMMY_Y,
                        DUMMY_HEALTH),
                new Monster(
                        "gftest_dummy_cube",
                        "jelly_cube",
                        "Character/NPC/Monster/Slime/Jelly/Jelly Cube/Jelly Cube 1",
                        .4f,
                        DUMMY_X[2],
                        DUMMY_Y,
                        DUMMY_HEALTH),
                new Monster(
                        "gftest_dummy_puppy",
                        "rocket_puppy",
                        "Character/NPC/Monster/Construct/Rocket Puppy/Rocket Puppy/Rocket Puppy 1",
                        .45f,
                        DUMMY_X[3],
                        DUMMY_Y,
                        DUMMY_HEALTH),
                new Monster(
                        "gftest_dummy_endurance",
                        "royal_jelly",
                        "Character/NPC/Monster/Boss/Royal Jelly (v2)/Royal Jelly (Stage 3)",
                        1.5f,
                        ENDURANCE_X,
                        ENDURANCE_Y,
                        ENDURANCE_HEALTH));
    }

    /**
     * One authored non-station actor: a stock config plus the native keys that are not editable
     * (child bindings and exported action graphs) and the fields a map author can edit.
     */
    private record Placed(
            String id,
            String config,
            String nativeKind,
            String nativeType,
            int handlerIndex,
            String shape,
            Float rotation,
            Map<String, Object> fixed,
            Map<String, Object> fields) {}

    /**
     * The pad and mechanics corner. Every binding, shape and field value is copied from the stock
     * scene that uses it: the heal pad and respawn pad from {@code advanced_training}, the damage
     * pad from the same scene, the door and its timed button from {@code advanced_training}, and
     * the breakable crate from {@code crash_site}. The placements are the only authored values.
     */
    private static List<Placed> mechanics() {
        var list = new ArrayList<Placed>();
        list.add(new Placed(
                "gftest_heal_pad",
                "Dynamic/Misc/Heal Pad",
                "Original",
                "com.threerings.tudey.data.actor.Actor",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras("heal-action", HEAL_ACTION),
                fields(
                        "x", HEAL_PAD_X,
                        "y", HEAL_PAD_Y,
                        "is-static", true,
                        "shape", "Rectangle",
                        "width", 1f,
                        "height", 1f,
                        "bounds-min-x", -.5f,
                        "bounds-min-y", -.5f,
                        "bounds-max-x", .5f,
                        "bounds-max-y", .5f,
                        "collision-flags", 0,
                        "collision-mask", 0,
                        "facing", -90f,
                        "heal", 40,
                        "heal-interval", 1f,
                        "heal-pad", true,
                        "tags", "")));
        list.add(new Placed(
                "gftest_damage_pad",
                "Dynamic/Misc/Damage Pad",
                "Generator",
                "com.threerings.projectx.dungeon.data.actor.Generator",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras(
                        "config.argument.Actor", "model|" + MODEL_BLOCK,
                        "config.argument.Damage", "float|1.0",
                        "config.argument.Delay", "int|5000",
                        "generated-damage", GENERATED_DAMAGE,
                        "child.config", "Block/Unbreakable/Clockworks, base",
                        "child.kind", "Block",
                        "child.native-type", "com.threerings.projectx.dungeon.data.actor.Block",
                        "child.source-shape", rectangle(1, 1)),
                fields(
                        "x", DAMAGE_PAD_X,
                        "y", DAMAGE_PAD_Y,
                        "is-static", true,
                        "shape", "Rectangle",
                        "width", 1f,
                        "height", 1f,
                        "bounds-min-x", -.5f,
                        "bounds-min-y", -.5f,
                        "bounds-max-x", .5f,
                        "bounds-max-y", .5f,
                        "collision-flags", 0,
                        "facing", -90f,
                        "delay", 5000,
                        "warning", 2000,
                        "tags", "",
                        "child.width", 1f,
                        "child.height", 1f,
                        "child.bounds-min-x", -.5f,
                        "child.bounds-min-y", -.5f,
                        "child.bounds-max-x", .5f,
                        "child.bounds-max-y", .5f,
                        "child.block-damage", true,
                        "child.collision-flags", 1,
                        "child.damage-mask", 0,
                        "child.is-static", true,
                        "child.shape", "Rectangle",
                        "child.tags", "")));
        list.add(new Placed(
                "gftest_respawn_pad",
                "Dynamic/Misc/Respawn Pad",
                "Generator",
                "com.threerings.projectx.dungeon.data.actor.Generator",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras(
                        "config.argument.Actor", "model|" + MODEL_FIRE_VIAL,
                        "config.argument.Damage", "data|{\"arguments\":{\"value\":{\"type\":\"null\"}},\"name\":\"content-argument\"}",
                        "config.argument.Delay", "int|5000",
                        "config.argument.Warning", "int|0",
                        "child.config", MODEL_FIRE_VIAL,
                        "child.kind", "Pickup",
                        "child.native-type", "com.threerings.projectx.dungeon.data.actor.Pickup",
                        "child.source-shape", circle(.4f)),
                fields(
                        "x", RESPAWN_PAD_X,
                        "y", RESPAWN_PAD_Y,
                        "is-static", true,
                        "shape", "Rectangle",
                        "width", 1f,
                        "height", 1f,
                        "bounds-min-x", -.5f,
                        "bounds-min-y", -.5f,
                        "bounds-max-x", .5f,
                        "bounds-max-y", .5f,
                        "collision-flags", 0,
                        "facing", -90f,
                        "delay", 5000,
                        "warning", 0,
                        "tags", "",
                        "child.shape", "Circle",
                        "child.radius", .4f,
                        "child.bounds-min-x", -.4f,
                        "child.bounds-min-y", -.4f,
                        "child.bounds-max-x", .4f,
                        "child.bounds-max-y", .4f,
                        "child.collision-flags", 16,
                        "child.is-static", true,
                        "child.pickup-item", "Pickup/Vial/Fire Vial",
                        "child.pickup-transient", true,
                        "child.vacuum-expansion", .6f,
                        "child.vacuum-speed", 8f,
                        "child.tags", "")));
        list.add(new Placed(
                "gftest_door",
                "Door/Iron Gate/Trigger 3",
                "Door",
                "com.threerings.projectx.dungeon.data.actor.Door",
                0,
                rectangle(1, 3),
                -1.5707964f,
                extras(
                        "config.argument.Open", "boolean|false",
                        "config.argument.Tag", "string|_door 2",
                        "config.argument.Variant", "string|Normal"),
                fields(
                        "x", DOOR_X,
                        "y", DOOR_Y,
                        "is-static", true,
                        "shape", "Rectangle",
                        "width", 1f,
                        "height", 3f,
                        "bounds-min-x", -.5f,
                        "bounds-min-y", -1.5f,
                        "bounds-max-x", .5f,
                        "bounds-max-y", 1.5f,
                        "collision-flags", 1,
                        "door-speed", 500,
                        "facing", -90f,
                        "start-open", false,
                        "tags", "_door 2")));
        list.add(new Placed(
                "gftest_button",
                "Dynamic/Switch/Button/Timed",
                "Switch",
                "com.threerings.projectx.dungeon.data.actor.Switch",
                0,
                circle(.4f),
                -1.5707964f,
                extras(
                        "source-key", BUTTON_ENTRY,
                        "config.argument.(On Signal)", "string|open",
                        "config.argument.(On Tag)", "string|_door 2",
                        "config.argument.Delay", "int|15000",
                        "config.argument.Tag", "string|_button 1"),
                fields(
                        "x", BUTTON_X,
                        "y", BUTTON_Y,
                        "is-static", true,
                        "shape", "Circle",
                        "radius", .4f,
                        "bounds-min-x", -.4f,
                        "bounds-min-y", -.4f,
                        "bounds-max-x", .4f,
                        "bounds-max-y", .4f,
                        "collision-flags", 0,
                        "facing", -90f,
                        "switch-mode", "button",
                        "switch-delay", 15000,
                        "state.0.signal", "",
                        "state.0.tag", "",
                        "state.1.signal", "open",
                        "state.1.tag", "_door 2",
                        "tags", "_button 1")));
        list.add(new Placed(
                "gftest_crate",
                "Block/Breakable/Haven",
                "Block",
                "com.threerings.projectx.dungeon.data.actor.Block",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras(),
                fields(
                        "x", CRATE_X,
                        "y", CRATE_Y,
                        "is-static", true,
                        "shape", "Rectangle",
                        "width", 1f,
                        "height", 1f,
                        "bounds-min-x", -.5f,
                        "bounds-min-y", -.5f,
                        "bounds-max-x", .5f,
                        "bounds-max-y", .5f,
                        "block-damage", true,
                        "collision-flags", 1,
                        "collision-mask", 0,
                        "damage-action", "destroy",
                        "damage-mask", 3,
                        "facing", -90f,
                        "tags", "")));
        return list;
    }

    /** Insertion-ordered field map; {@link Map#of} caps at ten pairs and has no stable order. */
    private static Map<String, Object> fields(Object... pairs) {
        return extras(pairs);
    }

    /** Stock {@code ConfigReference} spelling for the damage pad's spawned block. */
    private static final String MODEL_BLOCK = "{\"arguments\":{},\"name\":\"Block/Unbreakable/Clockworks, base\"}";

    /** Stock {@code ConfigReference} spelling for the respawn pad's spawned vial. */
    private static final String MODEL_FIRE_VIAL = "{\"arguments\":{},\"name\":\"Item/Pickups/Vial/Fire Vial\"}";

    /** Stock heal pad's exported heal effect graph, copied verbatim from the scene binding. */
    private static final String HEAL_ACTION = """
            {"actor":null,"children":[],"collisionMask":0,"collisionSourceType":"","config":{"arguments":{"Attach to Target":false,"Lifespan":1000,"Model":{"type":"model","value":{"arguments":{},"name":"particle/fx_heal.dat"}}},"name":"Basic"},"count":0,"facingType":"","kind":"FIRE_EFFECT","parameter":"","relative":false,"rotation":0.0,"rotationVariance":0.0,"stepSize":0.0,"steps":0,"stopOnFailure":false,"targetType":"Source","unsupportedType":"","values":[],"x":0.0,"y":0.0}""";

    /** Stock damage pad's exported damage metadata, copied verbatim from the scene binding. */
    private static final String GENERATED_DAMAGE = """
            {"arguments":{"value":{"class":"com.threerings.projectx.dungeon.config.DamageConfig$Normal","fields":[{"fieldType":"float","name":"amount","value":{"type":"float","value":1.0}},{"fieldType":"int","name":"flags","value":1},{"fieldType":"boolean","name":"shouldReact","value":true},{"fieldType":"boolean","name":"majorReact","value":false},{"fieldType":"com.threerings.projectx.dungeon.util.DamageSummary$DamageLimiter","name":"limiter","value":{"class":"com.threerings.projectx.dungeon.util.DamageSummary$DamageLimiter","name":"NONE","ordinal":0,"type":"enum"}}],"type":"object"}},"name":"metadata"}""";

    /** The stock native shape model for an axis-aligned box actor. */
    private static String rectangle(float width, float height) {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Rectangle\","
                + "\"fields\":[{\"fieldType\":\"float\",\"name\":\"width\",\"value\":{\"type\":\"float\",\"value\":"
                + width
                + "}},{\"fieldType\":\"float\",\"name\":\"height\",\"value\":{\"type\":\"float\",\"value\":"
                + height
                + "}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    /** The stock native shape model for a round station body. */
    private static String circle(float radius) {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Circle\","
                + "\"fields\":[{\"fieldType\":\"float\",\"name\":\"radius\",\"value\":{\"type\":\"float\",\"value\":"
                + radius
                + "}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    /** The stock training-hall Arsenal zone, extending three units south of its node. */
    private static String arsenalArea() {
        return "{\"arguments\":{\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Transformed\","
                + "\"fields\":[{\"fieldType\":\"com.threerings.tudey.shape.config.ShapeConfig\",\"name\":\"shape\","
                + "\"value\":{\"class\":\"com.threerings.tudey.shape.config.ShapeConfig$Rectangle\",\"fields\":["
                + "{\"fieldType\":\"float\",\"name\":\"width\",\"value\":{\"type\":\"float\",\"value\":3.7}},"
                + "{\"fieldType\":\"float\",\"name\":\"height\",\"value\":{\"type\":\"float\",\"value\":2.3}}],"
                + "\"type\":\"object\"}},{\"fieldType\":\"com.threerings.math.Transform2D\",\"name\":\"transform\","
                + "\"value\":{\"class\":\"com.threerings.math.Transform2D\",\"fields\":["
                + "{\"fieldType\":\"int\",\"name\":\"_type\",\"value\":1},"
                + "{\"fieldType\":\"com.threerings.math.Vector2f\",\"name\":\"_translation\",\"value\":{"
                + "\"class\":\"com.threerings.math.Vector2f\",\"fields\":["
                + "{\"fieldType\":\"float\",\"name\":\"x\",\"value\":{\"type\":\"float\",\"value\":0.0}},"
                + "{\"fieldType\":\"float\",\"name\":\"y\",\"value\":{\"type\":\"float\",\"value\":-1.95}}],"
                + "\"type\":\"object\"}},{\"fieldType\":\"float\",\"name\":\"_rotation\",\"value\":{\"type\":\"float\","
                + "\"value\":0.0}},{\"fieldType\":\"float\",\"name\":\"_scale\",\"value\":{\"type\":\"float\","
                + "\"value\":1.0}},{\"fieldType\":\"com.threerings.math.Matrix3f\",\"name\":\"_matrix\","
                + "\"value\":{\"type\":\"null\"}}],\"type\":\"object\"}}],\"type\":\"object\"}},\"name\":\"shape\"}";
    }

    private static Object fieldType(Object value) {
        return value instanceof Number ? "number" : value instanceof Boolean ? "boolean" : "text";
    }

    private static String bindings() throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        var fields = new LinkedHashMap<String, Object>();
        var types = new LinkedHashMap<String, Object>();
        for (var station : stations()) {
            var fixed = new LinkedHashMap<String, Object>();
            fixed.put("config", station.config());
            fixed.put("handler-index", Integer.toString(station.handlerIndex()));
            fixed.put("kind", station.nativeKind());
            fixed.put("native-type", station.nativeType());
            fixed.put("source-key", station.id());
            fixed.put("source-shape", station.shape());
            if (station.rotation() != null) fixed.put("rotation", Float.toString(station.rotation()));
            actors.put(station.id(), fixed);
            fields.put(station.id(), new ArrayList<>(station.fields().keySet()));
            var schema = new LinkedHashMap<String, Object>();
            for (var field : station.fields().entrySet()) schema.put(field.getKey(), fieldType(field.getValue()));
            types.put(station.id(), schema);
        }
        for (var placed : mechanics()) {
            var fixed = new LinkedHashMap<String, Object>();
            fixed.put("config", placed.config());
            fixed.put("handler-index", Integer.toString(placed.handlerIndex()));
            fixed.put("kind", placed.nativeKind());
            fixed.put("native-type", placed.nativeType());
            fixed.put("source-key", placed.id());
            fixed.put("source-shape", placed.shape());
            if (placed.rotation() != null) fixed.put("rotation", Float.toString(placed.rotation()));
            fixed.putAll(placed.fixed());
            actors.put(placed.id(), fixed);
            fields.put(placed.id(), new ArrayList<>(placed.fields().keySet()));
            var schema = new LinkedHashMap<String, Object>();
            for (var field : placed.fields().entrySet()) schema.put(field.getKey(), fieldType(field.getValue()));
            types.put(placed.id(), schema);
        }
        for (var monster : monsters()) {
            var fixed = new LinkedHashMap<String, Object>();
            fixed.put("config", monster.config());
            fixed.put("handler-index", "0");
            fixed.put("kind", "Monster");
            fixed.put("native-type", "com.threerings.projectx.dungeon.data.actor.Monster");
            fixed.put("source-key", monster.id());
            fixed.put("source-shape", circle(monster.radius()));
            actors.put(monster.id(), fixed);
            fields.put(monster.id(), new ArrayList<>(List.of("x", "y", "facing", "health")));
            var schema = new LinkedHashMap<String, Object>();
            for (var name : List.of("x", "y", "facing", "health")) schema.put(name, "number");
            types.put(monster.id(), schema);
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
        for (var placed : mechanics()) actors.put(placed.id(), placed.fields());
        for (var monster : monsters()) {
            var fields = new LinkedHashMap<String, Object>();
            fields.put("x", monster.x());
            fields.put("y", monster.y());
            fields.put("facing", -90);
            fields.put("health", monster.health());
            fields.put("monster-type", monster.type());
            actors.put(monster.id(), fields);
        }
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
