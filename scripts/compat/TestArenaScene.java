import com.threerings.config.ConfigManager;
import com.threerings.config.ConfigReference;
import com.threerings.projectx.dungeon.config.DungeonActorConfig;
import com.threerings.tudey.config.ActionConfig;
import com.threerings.tudey.config.AreaConfig;
import com.threerings.tudey.config.PlaceableConfig;
import com.threerings.tudey.config.TileConfig;
import com.threerings.tudey.data.TudeySceneModel;
import com.threerings.tudey.util.Coord;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.FireCatalog;

/**
 * Authoring tool: builds the custom combat-lab test arena from scratch.
 *
 * <p>The scene is generated, never copied: the only stock inputs are the client's configuration
 * names (tiles, placeables, scene globals, station actors, monster types) and stock scene bindings
 * for the practice mechanics, hazards, minerals and gallery pads. Geometry, placement, entry IDs,
 * spawn and every map file are produced here so the result stays reproducible and obviously
 * hand-built.
 *
 * <p>The arena carries every town station kind the graphical regression drives, in two rows of
 * ordinary map actors, so a station case runs on this one map instead of travelling to Haven. A
 * row of passive Training Bag actors gives a manual tester one body per monster family, a pickup
 * gallery shows the max-tier consumables, and the wings hold the hazard, trap and key stations.
 */
public final class TestArenaScene {
    private static final int SCENE_ID = 1500;
    private static final int MIN_X = -24, MAX_X = 23, MIN_Y = -16, MAX_Y = 15;
    // Centre of the arena, so the perimeter wall stays out of the opening shot and the knight has
    // room to move in every direction. Tile (0,-1) is a centre-cross plate, one step off the exact
    // four-tile corner.
    private static final float SPAWN_X = 0.5f, SPAWN_Y = -0.5f, SPAWN_FACING = 90f;
    // North row: the walking-side stations open a modal town dialog. South row: the alchemy line,
    // every stock machine plus the Sanctuary shrine. Six bodies on the north row leave a
    // three-unit staging gap between neighbours; the eight south counters are four units apart.
    private static final float NORTH_Y = 10.5f;
    private static final float[] NORTH_X = {-15f, -9f, -3f, 3f, 9f, 15f};
    private static final float SOUTH_Y = -8f;
    private static final float[] SOUTH_X = {-14.4f, -10.3f, -6.2f, -2.1f, 2f, 6.1f, 10.2f, 14.3f};
    private static final float SANCTUARY_X = -19.5f, SANCTUARY_Y = -8f;
    // Six passive Training Bags, one per family, in their own row between the north stations and
    // the gallery, with a clear approach lane on both sides.
    private static final float BAG_Y = 7f;
    private static final float[] BAG_X = {-15f, -9f, -3f, 3f, 9f, 15f};
    private static final float BAG_HEALTH = 2000f;
    // The pickup gallery: two centred rows of twelve pads, 2.4 units apart, leaving the middle
    // crossing open and clear of both station rows and the training bags.
    private static final float GALLERY_NORTH_Y = 3.5f, GALLERY_SOUTH_Y = -4.5f;
    private static final float GALLERY_X0 = -13.2f, GALLERY_STEP = 2.4f;
    private static final int GALLERY_ROW = 12;
    // Bottom row: mineral nodes, Heart 3 and Vitapod +30 line up south of the stations.
    private static final float BOTTOM_Y = -12.7f;
    private static final float MINERAL_X0 = -15f, MINERAL_STEP = 3f;
    private static final float HEART_X = 0f, VITAPOD_X = 3f;
    // East service lane: heal, damage and respawn pads, then the crate, laser, timed door,
    // gold door and spike pair in a single column. West lane: monster zoo beside the hazard bay.
    private static final float HEAL_PAD_X = 19.5f, HEAL_PAD_Y = 12.5f;
    private static final float RESPAWN_PAD_X = 19.5f, RESPAWN_PAD_Y = 8.5f;
    private static final float DAMAGE_PAD_X = 19.5f, DAMAGE_PAD_Y = 10.5f;
    private static final float DOOR_X = 19.5f, DOOR_Y = 1.8f, BUTTON_X = 19.5f, BUTTON_Y = -0.2f;
    private static final float CRATE_X = 19.5f, CRATE_Y = 6.5f;
    // Native floor-hazard tile footprints (top-left cell); their trap actors sit at the centre.
    private static final int[][] FLOOR_HAZARD_TILES = {{-22, 6}, {-22, 4}, {-22, 2}, {-22, 0}};
    private static final float BRAMBLE_X = -20.5f, BRAMBLE_Y = -2.5f;
    private static final float LASER_X = 18.3f, LASER_Y = 4.2f;
    private static final float ROCKET_X = 7.5f, ROCKET_Y = -12.7f;
    private static final int[][] SPIKE_TILES = {{16, -8}, {19, -8}};
    private static final float SPIKE_A_X = 17f, SPIKE_B_X = 20f, SPIKE_Y = -7f;
    private static final String SPIKE_TAG = "_trap 2";
    private static final float KEY_X = 17.3f, KEY_Y = -3.5f;
    private static final float LOCKED_DOOR_X = 19.5f, LOCKED_DOOR_Y = -3.5f;
    private static final float PLATE_X = 17.5f, PLATE_Y = -10.5f;
    private static final float LEVER_X = 19.5f, LEVER_Y = -10.5f;
    private static final float[][] ZOO = {
        {-18.2f, 12f}, {-18.2f, 10f}, {-18.2f, 8f}, {-18.2f, 6f}, {-18.2f, 4f}, {-18.2f, 2f}
    };
    // A native Switch delta carries its scene-entry key as an int, just like a stock placed
    // switch, so the authored button and the shrine use numeric source-keys instead of readable
    // ids.
    private static final String BUTTON_ENTRY = "9001", SHRINE_ENTRY = "9200";
    // The lab's south-east exit: a Haven elevator hull with a portal sensor over it, feeding the
    // arena. The arrival anchor sits one step north so a returning knight walks off the platform
    // into the lab. Portal tags follow the stock convention: the area's Portal action names the
    // destination entrance, and the destination marker carries the same name as its Tag.
    private static final float ELEVATOR_X = 21f, ELEVATOR_Y = -13f;
    private static final float ARRIVAL_X = 18f, ARRIVAL_Y = -13f, ARRIVAL_FACING = 90f;
    private static final int ARENA_SCENE_ID = 1501;
    private static final String ARENA_PORTAL = "to_pvp_arena",
            ARENA_ENTRANCE = "from_pvp_arena",
            REGION_TAG = "to_pvp_arena";
    private static final String FLOOR = "Clockworks/Floor, base/";
    private static final String WALL = "Clockworks/Wall/Blue panel x1 0";
    private static final String[] WALL_VARIANTS = {"1", "2", "3", "4"};
    private static final String TRAINING_MAP = "training/advanced_training";
    private static final String HEART_3 = "Item/Consumable/Hearts/Heart 3";
    private static final String VITAPOD_30 = "Gear/Dungeon/Vitapod/Health +30";
    private static final String BASE_FIRE_VIAL = "Pickup/Vial/Fire Vial";
    private static final String VITAPOD_FAILURE = "Player/Better Vitapod";
    private static final String DROP_ACTOR = "Item/Drop",
            DROP_TEXTURE = "2D/File/Colorized (Multiple)/Default",
            DROP_FAILURE_EFFECT = "Player/Full Inventory",
            DROP_COLORIZATION = "com.threerings.opengl.renderer.config.ColorizationConfig";
    private static final List<String> GALLERY_ITEMS = List.of(
            "Pickup/Vial/Ultra Fire Vial",
            "Pickup/Vial/Ultra Freeze Vial",
            "Pickup/Vial/Ultra Shock Vial",
            "Pickup/Vial/Ultra Poison Vial",
            "Pickup/Vial/Ultra Sleep Vial",
            "Pickup/Vial/Ultra Stun Vial",
            "Pickup/Vial/Ultra Curse Vial",
            "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Freeze Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Shock Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Poison Barrier, Ultra",
            "Pickup/Capsule/Health Capsule",
            "Pickup/Capsule/Super Health Capsule",
            "Pickup/Capsule/Ultra Health Capsule",
            "Pickup/Capsule/Remedy Capsule",
            "Pickup/Capsule/Buffs/Attack Booster",
            "Pickup/Capsule/Buffs/Defense Booster",
            "Pickup/Capsule/Orbital Line",
            "Pickup/Capsule/Blazing Speed",
            "Pickup/Capsule/Shadow Espresso",
            "Pickup/Capsule/Cursed Idol",
            "Pickup/Capsule/Mecha Knight Kit",
            "Pickup/Capsule/Artillery Beacon",
            "Pickup/Capsule/Auto Turret Kit");

    private static Method indexMethod;
    private static Method setTileMethod;
    private static ConfigManager configManager;
    private static Path projectContent;
    private static final Map<String, Map<String, Object>> STOCK_BINDINGS = new LinkedHashMap<>();

    private TestArenaScene() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3)
            throw new IllegalArgumentException(
                    "Usage: TestArenaScene game-directory map-folder stock-training-scene.dat");
        Path game = Path.of(args[0]), folder = Path.of(args[1]), template = Path.of(args[2]);
        projectContent =
                folder.toAbsolutePath().normalize().getParent().getParent().getParent();
        var manager = NativeConfig.load(game);
        configManager = manager;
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
        // Native floor-hazard tile pads render the stock grates/spikes beneath their trap actors.
        // Each multi-cell tile replaces the base top-left entry; the footprint is shadowed by the
        // stock scene model exactly like an imported training-hall hazard.
        String[] hazardTiles = {
            "Traps and Hazards/Floor/Fire/2x2",
            "Traps and Hazards/Floor/Freeze/2x2",
            "Traps and Hazards/Floor/Poison/2x2",
            "Traps and Hazards/Floor/Shock/2x2"
        };
        DungeonActorConfig.Trap.Cycle[] hazardCycles = {
            DungeonActorConfig.Trap.Cycle.B2,
            DungeonActorConfig.Trap.Cycle.B,
            DungeonActorConfig.Trap.Cycle.A,
            DungeonActorConfig.Trap.Cycle.A2
        };
        for (int i = 0; i < hazardTiles.length; i++)
            addHazardTile(
                    scene,
                    hazardTiles[i],
                    FLOOR_HAZARD_TILES[i][0],
                    FLOOR_HAZARD_TILES[i][1],
                    hazardCycles[i],
                    "(Signal Tag)");
        addHazardTile(
                scene,
                "Traps and Hazards/Floor/Spike/2x2",
                SPIKE_TILES[0][0],
                SPIKE_TILES[0][1],
                DungeonActorConfig.Trap.Cycle.A,
                SPIKE_TAG);
        addHazardTile(
                scene,
                "Traps and Hazards/Floor/Spike/2x2",
                SPIKE_TILES[1][0],
                SPIKE_TILES[1][1],
                DungeonActorConfig.Trap.Cycle.B2,
                SPIKE_TAG);

        var start = new TudeySceneModel.PlaceableEntry();
        start.placeable =
                new ConfigReference<PlaceableConfig>("Dynamic/Portal/Level Start", "Default Entrance", Boolean.TRUE);
        start.transform = new com.threerings.math.Transform3D(
                new com.threerings.math.Vector3f(SPAWN_X, SPAWN_Y, 0f), new com.threerings.math.Quaternion());
        placeableDefaults(start);
        scene.h(start);
        if (start.vP() <= 0) throw new IOException("Level start portal received no entry id");

        var arrival = new TudeySceneModel.PlaceableEntry();
        arrival.placeable = new ConfigReference<PlaceableConfig>("Dynamic/Portal/Destination", "Tag", ARENA_ENTRANCE);
        arrival.transform = new com.threerings.math.Transform3D(
                new com.threerings.math.Vector3f(ARRIVAL_X, ARRIVAL_Y, 0f), new com.threerings.math.Quaternion());
        placeableDefaults(arrival);
        scene.h(arrival);
        if (arrival.vP() <= 0) throw new IOException("Arrival anchor received no entry id");

        var elevator = new TudeySceneModel.PlaceableEntry();
        elevator.placeable = new ConfigReference<PlaceableConfig>("Dynamic/Elevator/Haven");
        elevator.transform = new com.threerings.math.Transform3D(
                new com.threerings.math.Vector3f(ELEVATOR_X, ELEVATOR_Y, 0f), new com.threerings.math.Quaternion());
        placeableDefaults(elevator);
        scene.h(elevator);

        Portal portal =
                addPortal(scene, ELEVATOR_X, ELEVATOR_Y, 2.4f, 2.4f, ARENA_SCENE_ID, REGION_TAG, ARENA_ENTRANCE);

        Path nativeDir = folder.resolve("native");
        Files.createDirectories(nativeDir);
        Files.createDirectories(folder.resolve("npcs"));
        byte[] layout = com.threerings.export.util.b.d(scene, false);
        Files.write(nativeDir.resolve("scene.dat"), layout);
        Files.writeString(nativeDir.resolve("bindings.json"), bindings(portal), StandardCharsets.UTF_8);
        Files.writeString(
                nativeDir.resolve("metadata.properties"), metadata(layout, nativeDir), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("map.yml"), mapYaml(), StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("portals.yml"), portalsYaml(start.vP(), arrival.vP()), StandardCharsets.UTF_8);
        writeActors(folder.resolve("actors.yml"));
        System.out.println("PASS: authored scene=" + SCENE_ID + " tiles=" + tiles + " start=" + start.vP()
                + " spawn=" + SPAWN_X + "," + SPAWN_Y + " stations="
                + stations().size() + " bags=" + bags().size() + " zoo=" + zoo().size() + " gallery="
                + GALLERY_ITEMS.size() + " placed=" + placedActors().size() + " globals="
                + globals(scene) + " entries=" + scene.amA().size());
    }

    private static int globals(TudeySceneModel scene) {
        int n = 0;
        for (var entry : scene.amA()) if (entry instanceof TudeySceneModel.GlobalEntry) n++;
        return n;
    }

    /**
     * Deterministic arena pattern: walled perimeter, trim border, a two-tile centre cross, a
     * two-tile promenade under each station row and a small plinth under every functional zone.
     * Everything else is plain base floor, so the eye reads the walking lanes without tile noise.
     */
    private static String tileAt(int x, int y) {
        if (x == MIN_X || x == MAX_X || y == MIN_Y || y == MAX_Y)
            return WALL + WALL_VARIANTS[Math.floorMod(x * 7 + y * 13, WALL_VARIANTS.length)];
        int border = Math.min(Math.min(x - MIN_X, MAX_X - x), Math.min(y - MIN_Y, MAX_Y - y));
        if (border == 1) return FLOOR + "Trim/Trim 0" + (1 + Math.floorMod(x * 5 + y * 3, 6));
        boolean axisX = x == -1 || x == 0, axisY = y == -1 || y == 0;
        if (axisX && axisY) return FLOOR + "Floor Plates, three";
        if (axisX || axisY) return FLOOR + "Floor Plate 01";
        if ((y == 10 || y == 11) && Math.abs(x) <= 16) return FLOOR + "Floor Plate 01";
        if ((y == 6 || y == 7) && Math.abs(x) <= 16) return FLOOR + "Floor Plate 01";
        if ((y == 3 || y == 4) && Math.abs(x) <= 14) return FLOOR + "Floor Plate 01";
        if ((y == -4 || y == -5) && Math.abs(x) <= 14) return FLOOR + "Floor Plate 01";
        if ((y == -8 || y == -7) && Math.abs(x) <= 16) return FLOOR + "Floor Plate 01";
        if ((y == -12 || y == -13) && x >= -16 && x <= 15) return FLOOR + "Floor Plate 01";
        if (x >= 16 && x <= 22 && y >= -12 && y <= 13) return FLOOR + "Floor Plate 01";
        if (x >= -23 && x <= -17 && y >= -6 && y <= 13) return FLOOR + "Floor Plate 01";
        return FLOOR + "Base 0" + (1 + Math.floorMod(x * 31 + y * 17, 4));
    }

    private static void addTile(TudeySceneModel scene, int x, int y, String tile, int rotation) throws Exception {
        addTile(scene, x, y, new ConfigReference<TileConfig>(tile), rotation);
    }

    private static void addTile(
            TudeySceneModel scene, int x, int y, ConfigReference<TileConfig> reference, int rotation) throws Exception {
        if (configManager.d(TileConfig.class, reference.getName()) == null)
            throw new IOException("Unknown stock tile config " + reference.getName());
        int index = (Integer) indexMethod.invoke(scene, reference);
        var entry = (TudeySceneModel.TileEntry) setTileMethod.invoke(scene, x, y, (index << 16) | (rotation & 3));
        if (!scene.h(entry)) throw new IOException("Refused tile at " + x + "," + y + " (" + reference.getName() + ")");
    }

    /** Insert a native multi-cell floor-hazard tile, replacing every base floor cell it covers. */
    private static void addHazardTile(
            TudeySceneModel scene, String tile, int x, int y, DungeonActorConfig.Trap.Cycle cycle, String tag)
            throws Exception {
        for (int dy = 0; dy < 2; dy++)
            for (int dx = 0; dx < 2; dx++) {
                var covered = new Coord(x + dx, y + dy);
                if (scene.bP(covered) != null) scene.bO(covered);
            }
        addTile(scene, x, y, new ConfigReference<TileConfig>(tile, "Cycle", cycle, "Tag", tag), 0);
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
        // South row: the alchemy line, every stock machine plus Event, Harvester and Krogmo.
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
        list.add(circleStation(
                "gftest_event_crafter",
                "Shop/Haven/Alchemy, Event",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCatalogCrafter",
                "Shop/Haven/Alchemy, Event",
                "Shop/Haven/Alchemy Machine, Event",
                "ui/minimap/vendor_alchemy.png",
                SOUTH_X[5],
                SOUTH_Y,
                1f,
                6f));
        list.add(circleStation(
                "gftest_harvester_crafter",
                "Shop/Haven/Alchemy, Harvester",
                "Agent",
                "com.threerings.tudey.data.actor.Agent",
                "OpenCatalogCrafter",
                "Shop/Haven/Alchemy, Harvester",
                "Shop/Shroud of Apocrea Event/Alchemy Obelisk",
                "ui/minimap/vendor_alchemy.png",
                SOUTH_X[6],
                SOUTH_Y,
                1f,
                0f));
        list.add(interactStation(
                "gftest_krogmo",
                "OpenCatalogCrafter",
                "scene.2.placed.5184",
                "Krogmo",
                SOUTH_X[7],
                SOUTH_Y,
                circle(.85f),
                -1.5707964f,
                extras(
                        "interaction-area",
                        true,
                        "interaction-offset-y",
                        .5,
                        "minimap-icon",
                        "ui/minimap/vendor_alchemy.png")));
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

    /** One placed monster: catalogue type id (or null for a Training Bag), config, placement. */
    private record Monster(String id, String type, String config, float radius, float x, float y, float health) {}

    /**
     * Native defense stats of the six passive Training Bags, transcribed from the stock client
     * monster configs in normal, piercing, elemental, shadow order. They are not in the spawnable
     * catalogue because bags are station actors, so the lab carries them explicitly.
     */
    private static final Map<String, float[]> BAG_DEFENSES = Map.of(
            "gftest_bag_beast", new float[] {20, 10, 1420, 20},
            "gftest_bag_construct", new float[] {20, 1420, 10, 20},
            "gftest_bag_fiend", new float[] {20, 10, 20, 1420},
            "gftest_bag_gremlin", new float[] {20, 20, 1420, 10},
            "gftest_bag_slime", new float[] {20, 1420, 20, 10},
            "gftest_bag_undead", new float[] {20, 20, 10, 1420});

    private static List<Monster> bags() {
        String base = "Character/NPC/Advanced Training Gym/Training Bag/Training Bag, ";
        return List.of(
                new Monster("gftest_bag_beast", null, base + "Beast", 1f, BAG_X[0], BAG_Y, BAG_HEALTH),
                new Monster("gftest_bag_construct", null, base + "Construct", 1f, BAG_X[1], BAG_Y, BAG_HEALTH),
                new Monster("gftest_bag_fiend", null, base + "Fiend", 1f, BAG_X[2], BAG_Y, BAG_HEALTH),
                new Monster("gftest_bag_gremlin", null, base + "Gremlin", 1f, BAG_X[3], BAG_Y, BAG_HEALTH),
                new Monster("gftest_bag_slime", null, base + "Slime", 1f, BAG_X[4], BAG_Y, BAG_HEALTH),
                new Monster("gftest_bag_undead", null, base + "Undead", 1f, BAG_X[5], BAG_Y, BAG_HEALTH));
    }

    private static List<Monster> zoo() {
        return List.of(
                new Monster(
                        "gftest_zoo_beast",
                        "dust_bunny",
                        "Character/NPC/Monster/Beast/Dust Bunny/Dust Bunny/Dust Bunny 1",
                        .4f,
                        ZOO[0][0],
                        ZOO[0][1],
                        3000f),
                new Monster(
                        "gftest_zoo_construct",
                        "rocket_puppy",
                        "Character/NPC/Monster/Construct/Rocket Puppy/Rocket Puppy/Rocket Puppy 1",
                        .45f,
                        ZOO[1][0],
                        ZOO[1][1],
                        3000f),
                new Monster(
                        "gftest_zoo_fiend",
                        "devilite",
                        "Character/NPC/Monster/Fiend/Devilite/Devilite/Devilite 1",
                        .5f,
                        ZOO[2][0],
                        ZOO[2][1],
                        3000f),
                new Monster(
                        "gftest_zoo_gremlin",
                        "gremlin_knocker",
                        "Character/NPC/Monster/Gremlin/Knocker/Knocker/Knocker 1",
                        .5f,
                        ZOO[3][0],
                        ZOO[3][1],
                        3000f),
                new Monster(
                        "gftest_zoo_slime",
                        "jelly_cube",
                        "Character/NPC/Monster/Slime/Jelly/Jelly Cube/Jelly Cube 1",
                        .4f,
                        ZOO[4][0],
                        ZOO[4][1],
                        3000f),
                new Monster(
                        "gftest_zoo_undead",
                        "spookat",
                        "Character/NPC/Monster/Undead/Spookat/Spookat/Spookat 1",
                        .4f,
                        ZOO[5][0],
                        ZOO[5][1],
                        3000f));
    }

    /** One authored non-station actor: fixed native keys plus the editable field values. */
    private record Placed(String id, Map<String, Object> fixed, Map<String, Object> fields) {}

    private static Placed authored(
            String id,
            String config,
            String nativeKind,
            String nativeType,
            int handlerIndex,
            String shape,
            Float rotation,
            Map<String, Object> fixedExtras,
            Map<String, Object> fields) {
        var fixed = new LinkedHashMap<String, Object>();
        fixed.put("config", config);
        fixed.put("handler-index", Integer.toString(handlerIndex));
        fixed.put("kind", nativeKind);
        fixed.put("native-type", nativeType);
        fixed.put("source-key", id);
        fixed.put("source-shape", shape);
        if (rotation != null) fixed.put("rotation", Float.toString(rotation));
        fixed.putAll(fixedExtras);
        return new Placed(id, fixed, fields);
    }

    /** A stock actor copied verbatim from an imported scene binding, only moved in the lab. */
    private static Placed stock(String id, String map, String config, float x, float y, String sourceKey)
            throws IOException {
        return stock(id, map, config, x, y, sourceKey, Map.of());
    }

    private static Placed stock(
            String id, String map, String config, float x, float y, String sourceKey, Map<String, Object> edits)
            throws IOException {
        var bindings = stockBindings(map);
        var actors = map(bindings.get("actors"), "actors");
        String key = null;
        for (var entry : actors.entrySet())
            if (config.equals(map(entry.getValue(), "actor").get("config"))) {
                key = entry.getKey();
                break;
            }
        if (key == null) throw new IOException("Stock actor not found: " + map + " / " + config);
        return copiedStock(id, map, bindings, key, x, y, sourceKey, edits);
    }

    /** Copy one exact stock actor binding, keeping its native config arguments intact. */
    private static Placed stockAt(
            String id, String map, String key, float x, float y, String sourceKey, Map<String, Object> edits)
            throws IOException {
        return copiedStock(id, map, stockBindings(map), key, x, y, sourceKey, edits);
    }

    private static Placed copiedStock(
            String id,
            String map,
            Map<String, Object> bindings,
            String key,
            float x,
            float y,
            String sourceKey,
            Map<String, Object> edits)
            throws IOException {
        var actors = map(bindings.get("actors"), "actors");
        var fixed = new LinkedHashMap<>(map(actors.get(key), "actor"));
        fixed.put("source-key", sourceKey == null ? id : sourceKey);
        var values = new LinkedHashMap<String, Object>();
        Object defaults = map(bindings.getOrDefault("actorDefaults", Map.of()), "defaults")
                .get(key);
        if (defaults != null) values.putAll(map(defaults, "defaults"));
        Path actorsYaml = projectContent.resolve("maps").resolve(map).resolve("actors.yml");
        if (Files.isRegularFile(actorsYaml)) {
            var yml = org.tortodrone.core.Yaml.read(actorsYaml);
            var editsYaml = map(yml.getOrDefault("actors", Map.of()), "actors");
            Object override = editsYaml.get(key);
            if (override == null) {
                var aliases = map(bindings.getOrDefault("actorAliases", Map.of()), "aliases");
                for (var alias : aliases.entrySet())
                    if (key.equals(alias.getValue())) {
                        override = editsYaml.get(alias.getKey());
                        break;
                    }
            }
            if (override != null) values.putAll(map(override, "actor values"));
        }
        values.put("x", x);
        values.put("y", y);
        values.putAll(edits);
        var allowed = map(bindings.get("actorFields"), "actor fields");
        var types = map(bindings.get("actorTypes"), "actor types");
        var names = list(allowed.get(key), "actor fields " + key);
        var schema = new LinkedHashMap<String, Object>();
        var sourceTypes = types.get(key) == null ? Map.of() : map(types.get(key), "actor types");
        for (Object name : names) {
            String field = (String) name;
            schema.put(field, sourceTypes.getOrDefault(field, "text"));
        }
        for (String field : values.keySet())
            if (!schema.containsKey(field)) throw new IOException("Copied field is not editable: " + id + "." + field);
        return new Placed(id, fixed, values);
    }

    private static Map<String, Object> stockBindings(String map) throws IOException {
        var cached = STOCK_BINDINGS.get(map);
        if (cached != null) return cached;
        Path file = projectContent.resolve("maps").resolve(map).resolve("native/bindings.json");
        var parsed = map(org.tortodrone.core.Json.parseCatalog(Files.readString(file)), "bindings " + map);
        STOCK_BINDINGS.put(map, parsed);
        return parsed;
    }

    private static Map<String, Object> map(Object value, String where) throws IOException {
        return org.tortodrone.core.Yaml.map(value, where);
    }

    private static List<?> list(Object value, String where) throws IOException {
        return org.tortodrone.core.Yaml.list(value, where);
    }

    /**
     * The lab's placed actors. Practice pads, hazards, traps, minerals and decor are copied from
     * the stock scene that uses them; the gallery pads are Respawn Pad generators that spawn the
     * native {@code Item/Drop}, {@code Item/Equip} and heart pickups.
     */
    private static List<Placed> placedActors() throws IOException {
        var list = new ArrayList<Placed>();
        list.addAll(mechanics());
        list.add(sanctuary());
        list.addAll(galleryPads());
        list.addAll(stockHazards());
        list.addAll(minerals());
        list.addAll(decor());
        return list;
    }

    private static List<Placed> mechanics() {
        var list = new ArrayList<Placed>();
        list.add(authored(
                "gftest_heal_pad",
                "Dynamic/Misc/Heal Pad",
                "Original",
                "com.threerings.tudey.data.actor.Actor",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras("heal-action", HEAL_ACTION),
                fields(
                        "x",
                        HEAL_PAD_X,
                        "y",
                        HEAL_PAD_Y,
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
                        "collision-mask",
                        0,
                        "facing",
                        -90f,
                        "heal",
                        40,
                        "heal-interval",
                        1f,
                        "heal-pad",
                        true,
                        "tags",
                        "")));
        list.add(authored(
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
                        "x",
                        DAMAGE_PAD_X,
                        "y",
                        DAMAGE_PAD_Y,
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
                        -90f,
                        "delay",
                        5000,
                        "warning",
                        2000,
                        "tags",
                        "",
                        "child.width",
                        1f,
                        "child.height",
                        1f,
                        "child.bounds-min-x",
                        -.5f,
                        "child.bounds-min-y",
                        -.5f,
                        "child.bounds-max-x",
                        .5f,
                        "child.bounds-max-y",
                        .5f,
                        "child.block-damage",
                        true,
                        "child.collision-flags",
                        1,
                        "child.damage-mask",
                        0,
                        "child.is-static",
                        true,
                        "child.shape",
                        "Rectangle",
                        "child.tags",
                        "")));
        list.add(authored(
                "gftest_respawn_pad",
                "Dynamic/Misc/Respawn Pad",
                "Generator",
                "com.threerings.projectx.dungeon.data.actor.Generator",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras(
                        "config.argument.Actor", "model|" + MODEL_FIRE_VIAL,
                        "config.argument.Damage",
                                "data|{\"arguments\":{\"value\":{\"type\":\"null\"}},\"name\":\"content-argument\"}",
                        "config.argument.Delay", "int|5000",
                        "config.argument.Warning", "int|0",
                        "child.config", MODEL_FIRE_VIAL,
                        "child.kind", "Pickup",
                        "child.native-type", "com.threerings.projectx.dungeon.data.actor.Pickup",
                        "child.source-shape", circle(.4f)),
                padFields(RESPAWN_PAD_X, RESPAWN_PAD_Y, "Pickup/Vial/Fire Vial", true, extras())));
        list.add(authored(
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
                        "x",
                        DOOR_X,
                        "y",
                        DOOR_Y,
                        "is-static",
                        true,
                        "shape",
                        "Rectangle",
                        "width",
                        1f,
                        "height",
                        3f,
                        "bounds-min-x",
                        -.5f,
                        "bounds-min-y",
                        -1.5f,
                        "bounds-max-x",
                        .5f,
                        "bounds-max-y",
                        1.5f,
                        "collision-flags",
                        1,
                        "door-speed",
                        500,
                        "facing",
                        -90f,
                        "start-open",
                        false,
                        "tags",
                        "_door 2")));
        list.add(authored(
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
                        "x",
                        BUTTON_X,
                        "y",
                        BUTTON_Y,
                        "is-static",
                        true,
                        "shape",
                        "Circle",
                        "radius",
                        .4f,
                        "bounds-min-x",
                        -.4f,
                        "bounds-min-y",
                        -.4f,
                        "bounds-max-x",
                        .4f,
                        "bounds-max-y",
                        .4f,
                        "collision-flags",
                        0,
                        "facing",
                        -90f,
                        "switch-mode",
                        "button",
                        "switch-delay",
                        15000,
                        "state.0.signal",
                        "",
                        "state.0.tag",
                        "",
                        "state.1.signal",
                        "open",
                        "state.1.tag",
                        "_door 2",
                        "tags",
                        "_button 1")));
        list.add(authored(
                "gftest_crate",
                "Block/Breakable/Haven",
                "Block",
                "com.threerings.projectx.dungeon.data.actor.Block",
                0,
                rectangle(1, 1),
                -1.5707964f,
                extras(),
                fields(
                        "x",
                        CRATE_X,
                        "y",
                        CRATE_Y,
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
                        "")));
        return list;
    }

    /** The Sanctuary shrine keeps its native compound interaction and its twelve recipes. */
    private static Placed sanctuary() throws IOException {
        return stock(
                "gftest_sanctuary",
                "level/sanctuary",
                "Shop/Sanctuary/Alchemy Shrine",
                SANCTUARY_X,
                SANCTUARY_Y,
                SHRINE_ENTRY,
                extras("facing", -90));
    }

    private static List<Placed> galleryPads() throws IOException {
        var list = new ArrayList<Placed>();
        var mechanics = stockMechanics();
        int index = 0;
        for (String item : GALLERY_ITEMS) {
            float x = GALLERY_X0 + GALLERY_STEP * (index % GALLERY_ROW);
            float y = index < GALLERY_ROW ? GALLERY_NORTH_Y : GALLERY_SOUTH_Y;
            list.add(consumablePad("gallery_" + slug(item), item, stockItemFields(mechanics, item), x, y));
            index++;
        }
        // Heart 3: the native heart pickup heals 120 and reports the max-health failure effect.
        list.add(simplePad(
                "gallery_heart_3",
                HEART_3,
                HEART_X,
                BOTTOM_Y,
                extras("child.pickup-heal", 120, "child.failure-effect", "Player/Max Health")));
        // Vitapod +30: the stock Item/Equip pickup grants gear in the vitapod slot (12).
        var vitapodModel = new StarterCatalog.Model(
                "item/consumable/vitapod/model.dat", Map.of("Variant", "Vitapod", "number", "30"));
        var vitapodArguments = new TreeMap<String, Object>();
        vitapodArguments.put("Dungeon Item", new StarterCatalog.Model(VITAPOD_30, Map.of()));
        vitapodArguments.put("Failure Effect", new StarterCatalog.Model(VITAPOD_FAILURE, Map.of()));
        vitapodArguments.put("Model", vitapodModel);
        var fixed = respawnPadFixed(new StarterCatalog.Model("Item/Equip", vitapodArguments));
        fixed.put("child.config", "Item/Equip");
        fixed.put("child.config.argument.Dungeon Item", "model|" + modelReference(VITAPOD_30));
        fixed.put("child.config.argument.Failure Effect", "model|" + modelReference(VITAPOD_FAILURE));
        fixed.put("child.config.argument.Model", "model|" + FireCatalog.modelJson(vitapodModel));
        var fields = padFields(
                VITAPOD_X,
                BOTTOM_Y,
                VITAPOD_30,
                true,
                extras(
                        "child.vacuum-expansion", 0f,
                        "child.vacuum-speed", 0f,
                        "child.collision-mask", 3,
                        "child.lifespan", 0,
                        "child.pickup-equip-slot", 12));
        list.add(generator("gallery_vitapod_30", fixed, fields));
        return list;
    }

    /** A consumable gallery pad built on the stock Item/Drop actor and colorized item icon. */
    private static Placed consumablePad(String id, String item, Map<String, Object> stock, float x, float y)
            throws IOException {
        var texture = dropTexture(stock);
        var arguments = new TreeMap<String, Object>();
        arguments.put("Failure Effect", new StarterCatalog.Model(DROP_FAILURE_EFFECT, Map.of()));
        arguments.put("Item", new StarterCatalog.Model(item, Map.of()));
        arguments.put("Loot", false);
        arguments.put("Party", false);
        arguments.put("Scale", "Large");
        arguments.put("Texture", texture);
        arguments.put("Variant", "item");
        var fixed = respawnPadFixed(new StarterCatalog.Model(DROP_ACTOR, arguments));
        fixed.put("child.config", DROP_ACTOR);
        fixed.put("child.config.argument.Item", "model|" + modelReference(item));
        fixed.put("child.config.argument.Texture", "model|" + FireCatalog.modelJson(texture));
        fixed.put("child.config.argument.Variant", "string|item");
        fixed.put("child.config.argument.Scale", "string|Large");
        fixed.put("child.config.argument.Party", "boolean|false");
        fixed.put("child.config.argument.Loot", "boolean|false");
        fixed.put("child.config.argument.Failure Effect", "model|" + modelReference(DROP_FAILURE_EFFECT));
        return generator(id, fixed, padFields(x, y, item, true, extras()));
    }

    /** The stock heart pickup pad, with no parameterized child config arguments. */
    private static Placed simplePad(String id, String childConfig, float x, float y, Map<String, Object> childExtras)
            throws IOException {
        var fixed = respawnPadFixed(new StarterCatalog.Model(childConfig, Map.of()));
        fixed.put("child.config", childConfig);
        return generator(id, fixed, padFields(x, y, null, false, childExtras));
    }

    /** Common Respawn Pad parameters; its Actor argument names the native pickup it spawns. */
    private static Map<String, Object> respawnPadFixed(StarterCatalog.Model actor) throws IOException {
        var fixed = new LinkedHashMap<String, Object>();
        fixed.put("config.argument.Actor", "model|" + FireCatalog.modelJson(actor));
        fixed.put(
                "config.argument.Damage",
                "data|{\"arguments\":{\"value\":{\"type\":\"null\"}},\"name\":\"content-argument\"}");
        fixed.put("config.argument.Delay", "int|5000");
        fixed.put("config.argument.Warning", "int|0");
        fixed.put("child.kind", "Pickup");
        fixed.put("child.native-type", "com.threerings.projectx.dungeon.data.actor.Pickup");
        fixed.put("child.source-shape", circle(.4f));
        return fixed;
    }

    private static Placed generator(String id, Map<String, Object> fixed, Map<String, Object> fields) {
        return authored(
                id,
                "Dynamic/Misc/Respawn Pad",
                "Generator",
                "com.threerings.projectx.dungeon.data.actor.Generator",
                0,
                rectangle(1, 1),
                -1.5707964f,
                fixed,
                fields);
    }

    /** {@code Item/Drop}'s Texture argument: the stock item's own icon file and colorizations. */
    private static StarterCatalog.Model dropTexture(Map<String, Object> item) throws IOException {
        String file = org.tortodrone.core.Yaml.text(item.get("icon-file"), "gallery item icon file");
        var arguments = new TreeMap<String, Object>();
        arguments.put("File", file);
        Object colorizations = item.get("icon-colorizations");
        if (colorizations instanceof String json && json.startsWith("{")) {
            var icon = FireCatalog.modelJson(json);
            if (icon.arguments().get("colorizations") instanceof FireCatalog.ListValue list)
                arguments.put("Colorizations", new FireCatalog.ListValue(DROP_COLORIZATION, list.values()));
        }
        return new StarterCatalog.Model(DROP_TEXTURE, arguments);
    }

    private static Map<String, Object> padFields(
            float x, float y, String item, boolean transientPickup, Map<String, Object> childExtras) {
        var fields = fields(
                "x",
                x,
                "y",
                y,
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
                -90f,
                "delay",
                5000,
                "warning",
                0,
                "tags",
                "",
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
                "child.vacuum-expansion",
                .6f,
                "child.vacuum-speed",
                8f,
                "child.tags",
                "");
        if (item != null) {
            fields.put("child.pickup-item", item);
            fields.put("child.pickup-transient", transientPickup);
        }
        fields.putAll(childExtras);
        return fields;
    }

    private static List<Placed> stockHazards() throws IOException {
        var list = new ArrayList<Placed>();
        String[] floors = {
            "Dynamic/Traps and Hazards/Floor/Fire",
            "Dynamic/Traps and Hazards/Floor/Freeze",
            "Dynamic/Traps and Hazards/Floor/Poison",
            "Dynamic/Traps and Hazards/Floor/Shock"
        };
        String[] names = {"fire", "freeze", "poison", "shock"};
        for (int i = 0; i < floors.length; i++)
            list.add(stock(
                    "gftest_hazard_" + names[i],
                    TRAINING_MAP,
                    floors[i],
                    FLOOR_HAZARD_TILES[i][0] + 1f,
                    FLOOR_HAZARD_TILES[i][1] + 1f,
                    null));
        // The shared trap-cycle table marks A and B2 as inverses, so the pair alternates.
        list.add(stockSpikes("gftest_spikes_a", TRAINING_MAP, SPIKE_A_X, SPIKE_Y, "A"));
        list.add(stockSpikes("gftest_spikes_b", TRAINING_MAP, SPIKE_B_X, SPIKE_Y, "B2"));
        list.add(stock(
                "gftest_bramble",
                "level/shadow_wildwoods_path",
                "Dynamic/Hazards/Bramble thicket/Bramble 3x3, 01",
                BRAMBLE_X,
                BRAMBLE_Y,
                null));
        list.add(stock(
                "gftest_laser",
                "level/ironclaw_workshop",
                "Dynamic/Traps and Hazards/Laser Objects/Roarmulus Laser (always on)",
                LASER_X,
                LASER_Y,
                null));
        list.add(stock(
                "gftest_rocket_block",
                "level/final_test",
                "Dynamic/Traps and Hazards/Rocket Block/Fire Block",
                ROCKET_X,
                ROCKET_Y,
                null));
        list.addAll(trapCorridor());
        return list;
    }

    /** The spike trap whose stock binding already carries the requested cycle. */
    private static Placed stockSpikes(String id, String map, float x, float y, String cycle) throws IOException {
        var bindings = stockBindings(map);
        var actors = map(bindings.get("actors"), "actors");
        for (var entry : actors.entrySet()) {
            var actor = map(entry.getValue(), "actor");
            if (!"Dynamic/Traps and Hazards/Floor/Spikes".equals(actor.get("config"))) continue;
            if (!"string|2x2".equals(actor.get("config.argument.Warning and Damage Size"))) continue;
            if (!String.valueOf(actor.get("config.argument.Cycle")).endsWith("|" + cycle)) continue;
            // The shared trap-cycle preset owns duration and offset; the stock binding is only
            // a carrier, so the requested cycle must be written into the editable values.
            return stockAt(id, map, entry.getKey(), x, y, null, extras("cycle", cycle));
        }
        throw new IOException("No stock spike trap carries cycle " + cycle);
    }

    private static List<Placed> trapCorridor() throws IOException {
        var list = new ArrayList<Placed>();
        list.add(stock(
                "gftest_gold_key",
                "level/shadow_wildwoods_ruins",
                "Dynamic/Lift Objects/Gold Key",
                KEY_X,
                KEY_Y,
                null));
        list.add(stock(
                "gftest_gold_door",
                "level/shadow_wildwoods_ruins",
                "Door/Iron Gate/Gold 3",
                LOCKED_DOOR_X,
                LOCKED_DOOR_Y,
                null,
                extras("tags", "_gold_door")));
        list.add(stock(
                "gftest_pressure_plate",
                TRAINING_MAP,
                "Dynamic/Switch/Pressure Plate/Base",
                PLATE_X,
                PLATE_Y,
                "9100",
                extras(
                        "tags", "_plate 2",
                        "state.0.signal", "RESET",
                        "state.0.tag", SPIKE_TAG,
                        "state.2.signal", "TOGGLE",
                        "state.2.tag", SPIKE_TAG)));
        list.add(stock(
                "gftest_lever",
                TRAINING_MAP,
                "Dynamic/Switch/Lever/Damage Toggle",
                LEVER_X,
                LEVER_Y,
                "9101",
                extras(
                        "tags", "_lever 1",
                        "state.0.signal", "toggle",
                        "state.0.tag", SPIKE_TAG,
                        "state.1.signal", "toggle",
                        "state.1.tag", SPIKE_TAG)));
        return list;
    }

    private static List<Placed> minerals() throws IOException {
        String[] configs = {
            "Block/Mineral/Crimsonite Node",
            "Block/Mineral/Dark Matter Node",
            "Block/Mineral/Luminite Node",
            "Block/Mineral/Moonstone Node",
            "Block/Mineral/Valestone Node"
        };
        var list = new ArrayList<Placed>();
        for (int i = 0; i < configs.length; i++)
            list.add(stock(
                    "gftest_mineral_"
                            + configs[i]
                                    .substring(configs[i].lastIndexOf('/') + 1)
                                    .toLowerCase()
                                    .replace(' ', '_'),
                    "town/arcade",
                    configs[i],
                    MINERAL_X0 + MINERAL_STEP * i,
                    BOTTOM_Y,
                    null));
        return list;
    }

    private static List<Placed> decor() throws IOException {
        var list = new ArrayList<Placed>();
        float[][] spots = {{-21.3f, 12.5f}, {17.5f, 12.5f}, {10.5f, BOTTOM_Y}, {14f, BOTTOM_Y}};
        for (int i = 0; i < spots.length; i++)
            list.add(stock(
                    "gftest_brazier_" + (i + 1),
                    "level/hall_of_heroes",
                    "Dynamic/Breakable Objects/Castle/Brazier, ground",
                    spots[i][0],
                    spots[i][1],
                    null,
                    extras("collision-flags", 0)));
        return list;
    }

    /** Insertion-ordered field map; {@link Map#of} caps at ten pairs and has no stable order. */
    private static Map<String, Object> fields(Object... pairs) {
        return extras(pairs);
    }

    private static String slug(String config) {
        return config.substring(config.lastIndexOf('/') + 1)
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
    }

    private static String modelReference(String model) {
        return "{\"arguments\":{},\"name\":\"" + model + "\"}";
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

    private static String bindings(Portal portal) throws IOException {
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
        for (var placed : placedActors()) {
            actors.put(placed.id(), placed.fixed());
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
            var editable = monsterFields(monster);
            fields.put(monster.id(), new ArrayList<>(editable.keySet()));
            var schema = new LinkedHashMap<String, Object>();
            for (var field : editable.entrySet()) schema.put(field.getKey(), fieldType(field.getValue()));
            types.put(monster.id(), schema);
        }
        var root = new LinkedHashMap<String, Object>();
        root.put("actorAliases", Map.of());
        root.put("actorDefaults", Map.of());
        root.put("actorFields", fields);
        root.put("actorTypes", types);
        root.put("actors", actors);
        root.put("npcs", Map.of());
        root.put("portalAliases", Map.of(ARENA_PORTAL, Integer.toString(portal.id())));
        root.put(
                "portals",
                Map.of(Integer.toString(portal.id()), Map.of("shape", "polygon", "vertices", portal.vertices())));
        root.put("entranceAngles", Map.of());
        root.put("mechanicFields", List.of());
        root.put("mechanics", mechanicsRows());
        // The arena uses the same practice rules as a training hall, so it opts into the shared
        // combat table (player base health, masks, gear, monster impulse levels) and the native
        // status defaults. Its traps reference the shared trap cycles.
        root.put("shared", List.of("combat", "statuses", "trap-cycles"));
        root.put("testScene", true);
        return org.tortodrone.core.Json.stringify(root) + "\n";
    }

    private static Map<String, Object> stockMechanics() throws IOException {
        return map(stockBindings(TRAINING_MAP).get("mechanics"), "mechanics");
    }

    /** The stock training item row keyed by its field name (without the {@code item.<n>.} prefix). */
    private static Map<String, Object> stockItemFields(Map<String, Object> mechanics, String config)
            throws IOException {
        String prefix = "item." + stockItemIndex(mechanics, config) + ".";
        var fields = new LinkedHashMap<String, Object>();
        for (var entry : mechanics.entrySet())
            if (entry.getKey().startsWith(prefix))
                fields.put(entry.getKey().substring(prefix.length()), entry.getValue());
        return fields;
    }

    private static String stockItemIndex(Map<String, Object> mechanics, String config) throws IOException {
        for (var entry : mechanics.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("item.") && key.endsWith(".config") && config.equals(entry.getValue()))
                return key.split("\\.")[1];
        }
        throw new IOException("No stock item row for gallery config " + config);
    }

    /** Copy the 24 gallery rows plus the base Fire Vial from stock training, keeping indices. */
    private static Map<String, Object> mechanicsRows() throws IOException {
        var source = stockMechanics();
        var rows = new LinkedHashMap<String, Object>();
        var indices = new LinkedHashSet<String>();
        var configs = new ArrayList<>(GALLERY_ITEMS);
        configs.add(BASE_FIRE_VIAL);
        for (String item : configs) {
            String index = stockItemIndex(source, item);
            for (var entry : source.entrySet())
                if (entry.getKey().startsWith("item." + index + ".")) rows.put(entry.getKey(), entry.getValue());
            indices.add(index);
        }
        rows.put("items", String.join(",", indices));
        return rows;
    }

    private static List<Monster> monsters() {
        var all = new ArrayList<Monster>();
        all.addAll(bags());
        all.addAll(zoo());
        return all;
    }

    /** Editable placement fields shared by bindings and actors.yml. */
    private static Map<String, Object> monsterFields(Monster monster) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("x", monster.x());
        fields.put("y", monster.y());
        fields.put("facing", -90);
        fields.put("health", monster.health());
        if (monster.type() != null) return fields; // catalogue expansion supplies the native stats
        float[] defenses = BAG_DEFENSES.get(monster.id());
        if (defenses == null) throw new IllegalStateException("Missing native bag defenses for " + monster.id());
        fields.put("damage-mask", 3);
        fields.put("impulse-level", 20);
        fields.put("defense.normal", defenses[0]);
        fields.put("defense.piercing", defenses[1]);
        fields.put("defense.elemental", defenses[2]);
        fields.put("defense.shadow", defenses[3]);
        fields.put("show-health", true);
        fields.put("speed", 0);
        fields.put("targeted-speed", 0);
        fields.put("turn-rate", 0);
        return fields;
    }

    private static void writeActors(Path file) throws IOException {
        var actors = new LinkedHashMap<String, Object>();
        for (var station : stations()) actors.put(station.id(), station.fields());
        for (var placed : placedActors()) actors.put(placed.id(), placed.fields());
        for (var monster : monsters()) {
            var fields = monsterFields(monster);
            if (monster.type() != null) fields.put("monster-type", monster.type());
            actors.put(monster.id(), fields);
        }
        var root = new LinkedHashMap<String, Object>();
        root.put("actors", actors);
        Files.deleteIfExists(file);
        org.tortodrone.core.Yaml.write(file, root);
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
            String areaTag,
            String entrance)
            throws Exception {
        var area = new TudeySceneModel.AreaEntry();
        var tagged = new ActionConfig.TaggedPortal();
        tagged.tag = entrance;
        area.area = new ConfigReference<AreaConfig>(
                "Portals/Portal", "Scene ID", destination, "Tag", areaTag, "Portal", tagged);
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

    private static String portalsYaml(int startId, int arrivalId) {
        return "entrances:\n"
                + "  level_start:\n"
                + "    id: " + startId + "\n"
                + "    facing: " + (int) SPAWN_FACING + "\n"
                + "    x: " + SPAWN_X + "\n"
                + "    y: " + SPAWN_Y + "\n"
                + "  " + ARENA_ENTRANCE + ":\n"
                + "    id: " + arrivalId + "\n"
                + "    facing: " + (int) ARRIVAL_FACING + "\n"
                + "    x: " + ARRIVAL_X + "\n"
                + "    y: " + ARRIVAL_Y + "\n"
                + "portals:\n"
                + "  " + ARENA_PORTAL + ":\n"
                + "    destination: pvp_arena\n"
                + "    entrance: from_combat_lab\n";
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
