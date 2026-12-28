import com.threerings.projectx.client.ProjectXApp;
import com.threerings.projectx.dungeon.data.actor.Dungeoneer;
import com.threerings.projectx.item.data.Item;
import com.threerings.tudey.data.actor.Actor;
import com.threerings.tudey.dobj.SceneDeltaEvent;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.tortodrone.account.AccountStore;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.InputBits;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.ScenePortals;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.world.TownMovement;

/** Unchanged native controller/sprite/framebuffer probe; launched only by CheckCombatRendering. */
public final class CombatRenderingCheck {
    private record Action(String name, String weapon, int flags, int held, int required, boolean projectile) {}

    private record Heading(float rotation, float variance) {}

    private final Map<Integer, List<Heading>> needleHeadings = new HashMap<>();
    private static final String SWORD = "Weapon/Sword/Calibur",
            GUN = "Weapon/Handgun/Proto Gun",
            BOMB = "Weapon/Bomb/Blast Bomb";
    private static final String NEEDLE = "Weapon/Handgun/Blitz Needle";
    private static final List<Action> ACTIONS = List.of(
            new Action("sword", SWORD, InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("sword-charge", SWORD, InputBits.ACTION, 4000, KnightCombat.CHARGED, false),
            new Action("gun", GUN, InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("gun-charge", GUN, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            // An early release emits the stock one-millisecond, invisible Dud.
            new Action("bomb", BOMB, InputBits.ACTION, 120, KnightCombat.INCOMPLETE, false),
            new Action("bomb-charge", BOMB, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("defense", SWORD, InputBits.DEFEND, 700, KnightCombat.DEFENSE, false),
            new Action("bash", SWORD, InputBits.SHIELD_BASH, 120, KnightCombat.BASH, false),
            new Action("dodge", SWORD, InputBits.DODGE, 120, KnightCombat.DODGE, false),
            new Action("blitz-needle", NEEDLE, InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("blitz-needle-charge", NEEDLE, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("amputator", "Weapon/Sword/Amputator", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action(
                    "amputator-charge", "Weapon/Sword/Amputator", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action(
                    "combuster-charge", "Weapon/Sword/Combuster", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("pulsar", "Weapon/Handgun/Pulsar", InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("pulsar-charge", "Weapon/Handgun/Pulsar", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action(
                    "alchemer-charge",
                    "Weapon/Handgun/Voltech Alchemer Mk II",
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new Action(
                    "tortofist-charge",
                    "Weapon/Handgun/Tortafist/Grand Tortofist",
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true));
    /**
     * Broad but shallow client smoke: one press per weapon family picks up equipment
     * convergence, authoritative activity, native animation and projectiles. Sword/gun presses
     * stay fast; charges and the specialized bomb families hold long enough to throw a real
     * projectile, because an early bomb release only emits the stock invisible Dud.
     */
    private static final List<Action> RAPID_ACTIONS = List.of(
            new Action("sword", SWORD, InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("sword-charge", SWORD, InputBits.ACTION, 4000, KnightCombat.CHARGED, false),
            new Action("gun", GUN, InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("gun-charge", GUN, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            // Deliberate early release: keeps the stock one-millisecond Dud path covered.
            new Action("bomb", BOMB, InputBits.ACTION, 120, KnightCombat.INCOMPLETE, false),
            new Action("bomb-charge", BOMB, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("defense", SWORD, InputBits.DEFEND, 700, KnightCombat.DEFENSE, false),
            new Action("bash", SWORD, InputBits.SHIELD_BASH, 120, KnightCombat.BASH, false),
            new Action("dodge", SWORD, InputBits.DODGE, 120, KnightCombat.DODGE, false),
            new Action("troika", "Weapon/Sword/Troika", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("cutter", "Weapon/Sword/Cutter", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("flourish", "Weapon/Sword/Flourish", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action(
                    "rocket-hammer", "Weapon/Sword/Rocket Hammer 3", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("combuster", "Weapon/Sword/Combuster", InputBits.ACTION, 120, KnightCombat.NORMAL, false),
            new Action("magnus", "Weapon/Handgun/Magnus", InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("needle", NEEDLE, InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action("pulsar", "Weapon/Handgun/Pulsar", InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new Action(
                    "alchemer",
                    "Weapon/Handgun/Voltech Alchemer Mk II",
                    InputBits.ACTION,
                    120,
                    KnightCombat.NORMAL,
                    true),
            new Action(
                    "tortofist",
                    "Weapon/Handgun/Tortafist/Grand Tortofist",
                    InputBits.ACTION,
                    120,
                    KnightCombat.NORMAL,
                    false),
            new Action("crystal-bomb", "Weapon/Bomb/Crystal Bomb", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("vaporizer", "Weapon/Bomb/Fiery Vaporizer", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action(
                    "electron-bomb", "Weapon/Bomb/Electron Bomb", InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new Action("vortex", "Weapon/Bomb/Graviton Vortex", InputBits.ACTION, 4000, KnightCombat.CHARGED, true));

    private final ProjectXApp app;
    private final Path output;
    private final boolean peer;
    private final boolean trainingOnly;
    private boolean readyRoomOnly;
    private boolean readyRoomMailOnly;
    private boolean readyRoomForgeOnly;
    private boolean initialWorldReturnRequested;
    private boolean freshOpening;
    private boolean campStory, campStoryReturn, campProgression, campProgressionReturn;
    private int campPanel;
    private long campResponseAt;
    private int readyRoomDestination = 1;
    private Confirm openingCreation;
    private boolean dialogueOnly;
    private boolean townDialogsOnly;
    private boolean depotOnly, boxesOnly, multiplayerOnly, sharedWorldOnly, itemsOnly;
    private boolean hazardsOnly;
    private boolean healthOnly, arsenalBlinkOnly, arsenalStationOnly;
    private boolean movementOnly;
    private boolean playabilityOnly;
    private boolean rapidOnly;
    private boolean adminToolsOnly;
    private int adminMonstersBefore;
    private boolean layoutVerified;
    private int rapidEquipmentIndex, rapidSpriteIndex;
    private boolean rapidEquipmentRequested, rapidSpriteRequested, rapidSpritePressed;
    private float rapidBumpFromX, rapidBumpFromY;
    private boolean rapidBumpBackedOff, rapidBumpHeld, rapidBumpReached, rapidFinalCaptured;
    private int rapidBumpFrames;
    private boolean vortexShieldOnly;
    private boolean equipmentGroups;
    private boolean partyHudOnly;
    private int partyBots;
    private boolean partyMissionOnly;
    private boolean partyLobbyInvite;
    private Confirm partyCapConfirm, partyMissionConfirm;
    private boolean partyMissionStarted;
    private boolean partyMissionPrivate;
    private long partyLobbyRenderedAt;
    private long partyLobbyInvitedAt;
    private long partyNextInviteAt;
    private final Map<String, Long> partyInvites = new HashMap<>();
    private boolean partyHudPassed;
    private long partyHudCaptureAt;
    private List<Action> actions = ACTIONS;
    private int healthMaximum;
    private float hazardX, hazardY;
    private float peerStartX, peerStartY;
    private float peerRenderedX, peerRenderedY;
    private boolean peerBaseline, peerMotion;
    private final Map<Integer, Actor> authoritative = new HashMap<>();
    private final Set<Integer> activities = new TreeSet<>(), renderedActivities = new TreeSet<>();
    private final Set<String> animations = new TreeSet<>();
    private final Set<Integer> capturedProjectiles = new HashSet<>();
    private final Map<Integer, Actor> projectileCandidates = new HashMap<>();
    private final Map<Integer, List<com.threerings.config.ConfigReference<?>>> expectedTransients = new HashMap<>();
    private final Set<Integer> previousActors = new HashSet<>();
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private final List<Future<?>> writes = new ArrayList<>();
    private static final int[] TOUR = {2, 3, 445, 30893, 318};
    private int tour;
    private int stage, index, frames, lastStamp, actionStamp, requiredStarted, burstFrames;
    private float moveX, moveY;
    private long deadline, started, nextFrame, lastStatus;
    private boolean listening, released, projectile, aftermath, done, passed;
    private boolean windowPrepared;
    private int windowRequestWidth = 1024, windowRequestHeight = 600;
    /** Requested window origin, or -1 to leave placement to the window manager. */
    private int windowRequestX = -1, windowRequestY = -1;
    /** False when the stock client owns the window size, so nothing may pin it. */
    private boolean windowPinSize = true;

    private boolean needleFacingReady, needleNormalSeen, needleChargedSeen;
    private float needleNormalFacing;
    private boolean actionPositioned;
    private List<float[]> actionRoute = List.of();
    private int actionRouteIndex;
    private long actionPositionStarted;
    private long trainingSince;
    private int konwayActor, konwayRouteIndex;
    private List<float[]> konwayRoute = List.of();
    private long konwayStarted;
    private Confirm conversationResponse;
    private String initialConversationMessage;
    private org.tortodrone.core.world.MapScene trainingMap;
    private int vialPickupActor;
    private long vialItemId, vialSearchSince, vialLiftActor, vialQuickbarAwaitSince, vialQuickbarSettled;
    private String vialItemConfig;
    private int vialCountBefore;
    private boolean vialThrownCaptured;
    private Confirm vialQuickbarReply, vialUseReply;
    private Confirm equip;
    private String lastAnimation = "";
    private Throwable failure;
    /** Free-movement acceptance in one scene: load it, drive the stock controller, verify motion. */
    private boolean exploreOnly;

    private int exploreScene;
    private boolean exploreWorldRequested,
            exploreTravelRequested,
            exploreInteract,
            exploreExit,
            exploreBreak,
            exploreRocket,
            exploreShell;
    private int exploreBreakTarget;
    private String exploreBreakName = "";
    private List<float[]> exploreBreakRoute = List.of();
    private int exploreBreakStep;
    private long exploreBreakAt;
    private int exploreRocketBlock;
    private long exploreRocketAt;
    private long exploreShellAt;
    private boolean exploreShellStarted;
    private static final String SHELL = "Dynamic/Lift Objects/Bomb Shell";
    private static final String SHELL_BULLET = "Dynamic/Lift Objects/Parts/Bomb Shell (Bullet)";
    private static final String ROCKET_BLOCK = "Dynamic/Traps and Hazards/Rocket Block/Rocket Block";
    private static final String ROCKET_SHOT = "Bullet/Dynamic Objects/Rocket Block/Rocket Block Rocket";
    private org.tortodrone.core.world.SceneContent.Entry exploreInteractionEntry;
    private List<float[]> exploreInteractionRoute = List.of();
    private int exploreInteractionStep;
    private boolean exploreInteractionPressed;
    private long exploreInteractionPressedAt;
    private long exploreInteractionLogAt, exploreInteractionStallAt;
    private float exploreInteractionBest;
    private org.tortodrone.core.world.ScenePortals.Trigger exploreExitTrigger;
    private List<float[]> exploreExitRoute = List.of();
    private int exploreExitStep, exploreExitDestination;
    private long exploreExitAt;
    private long exploreTravelAt, exploreStepAt;
    private long exploreDriftAt, lastProbeTickAt, focusLostAt, focusRequestedAt;
    private final boolean exploreTrace = System.getenv("TORTODRONE_GFX_TRACE") != null;
    // Perf runs skip screenshot encoding; the rendered-pixel assertion is then unavailable.
    private final boolean noCapture = System.getenv("TORTODRONE_GFX_NO_CAPTURE") != null;
    private float exploreFromX, exploreFromY;
    private boolean exploreMovementChecked;
    private int exploreDirection;
    /** Imported mission acceptance: start shadow_beast through the native service and read its bar. */
    private boolean missionOnly;

    private boolean missionWorldRequested, missionStarted;
    private long missionStartedAt;
    private Confirm missionConfirm;
    private boolean mailCampaign;

    private CombatRenderingCheck(ProjectXApp app, Path output, boolean peer, boolean trainingOnly) {
        this.app = app;
        this.output = output;
        this.peer = peer;
        this.trainingOnly = trainingOnly;
        deadline = System.nanoTime() + (peer ? 480 : trainingOnly ? 420 : 380) * 1_000_000_000L;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--seed-camp")) {
            // Explicit legacy Camp checkpoint; current tutorial completions go to Haven.
            try (var store = new AccountStore(Path.of(args[1]))) {
                store.create("LanPlayer", "lan-test-password".toCharArray());
                char[] password = AccountStore.transform("lan-test-password".toCharArray());
                try {
                    var characters = store.authenticate("LanPlayer", password).characters();
                    var knight = characters.createForOpening(
                            new Knight(
                                    0,
                                    "Town-Knight",
                                    "Gear/Helm/Spiral Sallet (Blue)",
                                    "Gear/Armor/Spiral Culet (Blue)",
                                    null,
                                    null,
                                    "Blue",
                                    1,
                                    2,
                                    0,
                                    0),
                            1);
                    int world = characters.worldProfile(knight.name(), 1).worldId();
                    new org.tortodrone.storage.Database(Path.of(args[1]), false).write(c -> {
                        try (var s = c.prepareStatement("UPDATE metadata SET value=1 WHERE key=?")) {
                            s.setString(1, "world." + world + ".opening-stage");
                            s.executeUpdate();
                        }
                        return null;
                    });
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--seed-opening")) {
            try (var store = new AccountStore(Path.of(args[1]))) {
                store.create("LanPlayer", "lan-test-password".toCharArray());
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--seed-mission")) {
            seed(Path.of(args[1]));
            try (var store = new AccountStore(Path.of(args[1]), true)) {
                var profile = store.worldProfile("LanPlayer", "Town-Knight");
                new org.tortodrone.storage.Database(Path.of(args[1]), false).write(c -> {
                    try (var s = c.prepareStatement(
                            "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                        s.setString(1, "knight.progress." + profile.worldId() + ".rank");
                        s.executeUpdate();
                    }
                    return null;
                });
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--seed-mail")) {
            seed(Path.of(args[1]));
            try (var store = new AccountStore(Path.of(args[1]), true)) {
                var profile = store.worldProfile("LanPlayer", "Town-Knight");
                var house = store.auctions();
                long now = System.currentTimeMillis();
                house.campaigns()
                        .save(
                                0,
                                0,
                                now - 60_000,
                                now + 86_400_000L,
                                6,
                                "Tortodrone Staff",
                                "Campaign letter",
                                "A campaign letter.",
                                10,
                                0,
                                List.of(new org.tortodrone.storage.MailCampaignStore.Gift(
                                        "Material/Gel Drop", 2, false)));
                house.campaigns()
                        .sendTo(
                                profile.worldId(),
                                5,
                                "Tortodrone Staff",
                                "Direct letter",
                                "A direct letter.",
                                0,
                                0,
                                List.of(new org.tortodrone.storage.MailCampaignStore.Gift(
                                        "Rarity/Fire Crystal/Cracked", 1, false)));
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--seed-party-hud")) {
            seed(Path.of(args[1]));
            try (var store = new AccountStore(Path.of(args[1]))) {
                for (int i = 1; i <= 20; i++) {
                    String user = "HudPlayer" + i;
                    store.create(user, "lan-test-password".toCharArray());
                    char[] password = AccountStore.transform("lan-test-password".toCharArray());
                    try {
                        store.authenticate(user, password)
                                .characters()
                                .create(new Knight(
                                        0,
                                        partyKnight(i),
                                        "Gear/Helm/Spiral Sallet (Blue)",
                                        "Gear/Armor/Spiral Culet (Blue)",
                                        null,
                                        null,
                                        "Blue",
                                        1,
                                        2,
                                        0,
                                        0));
                    } finally {
                        Arrays.fill(password, '\0');
                    }
                }
            }
            return;
        }
        if (args[0].equals("--seed-gftest") && (args.length == 2 || args.length == 3)) {
            gftestSeed(Path.of(args[1]), args.length == 3 ? Path.of(args[2]) : null);
            return;
        }
        if (args.length == 2 && args[0].equals("--seed-manual")) {
            seed(Path.of(args[1]));
            System.exit(0);
        }
        if (args.length == 2
                && (args[0].equals("--seed-equipment")
                        || args[0].equals("--seed-items")
                        || args[0].equals("--seed-multiplayer")
                        || args[0].equals("--seed-boxes")
                        || args[0].equals("--seed")
                        || args[0].equals("--seed-rapid")
                        || args[0].equals("--seed-admin")
                        || args[0].equals("--seed-depot")
                        || args[0].equals("--seed-forge"))) {
            seed(Path.of(args[1]));
            if (args[0].equals("--seed-equipment") || args[0].equals("--seed-rapid")) seedEquipment(Path.of(args[1]));
            if (args[0].equals("--seed-admin"))
                try (var store = new AccountStore(Path.of(args[1]))) {
                    store.setGameMaster("LanPlayer", true);
                }
            if (args[0].equals("--seed-items"))
                try (var store = new AccountStore(Path.of(args[1]))) {
                    for (String config : ITEM_ACTIONS) store.grantItems("LanPlayer", "Town-Knight", config, 2, -1, -1);
                }
            if (args[0].equals("--seed-multiplayer"))
                try (var store = new AccountStore(Path.of(args[1]))) {
                    store.grantItems("LanPlayer", "Town-Knight", "Upgrade/Prize Box/Surge Prize Box", 1, -1, -1);
                    store.grantItems("PeerPlayer", "Peer-Knight", "Usable/Confetti", 2, -1, -1);
                }
            if (args[0].equals("--seed-boxes")) seedBoxes(Path.of(args[1]));
            if (args[0].equals("--seed-forge")) forgeSeed(Path.of(args[1]));
            if (args[0].equals("--seed-depot"))
                try (var store = new AccountStore(Path.of(args[1]))) {
                    store.setCurrency(
                            "LanPlayer", "Town-Knight", org.tortodrone.core.character.Currency.CROWNS, 100000, -1, -1);
                    store.setCurrency(
                            "LanPlayer", "Town-Knight", org.tortodrone.core.character.Currency.ENERGY, 100000, -1, -1);
                    var depot = store.depot();
                    var snapshot = depot.snapshot();
                    var key = snapshot.offers().stream()
                            .filter(o -> o.good().item().equals("Ticket/Keys/Silver Key"))
                            .findFirst()
                            .orElseThrow();
                    depot.schedule(
                            snapshot.revision(),
                            new org.tortodrone.storage.DepotStore.Promotion(
                                    0, key.id(), 0, Long.MAX_VALUE, 0, 500, 750, true, false));
                }
            return;
        }
        boolean peer = args.length >= 4 && args[0].equals("--peer");
        if (peer) args = Arrays.copyOfRange(args, 1, args.length);
        boolean sharedWorldOnly = Arrays.asList(args).contains("--multiplayer-world-only");
        boolean multiplayerOnly = sharedWorldOnly || Arrays.asList(args).contains("--multiplayer-only");
        boolean exploreOnly = Arrays.asList(args).contains("--explore-only");
        boolean missionOnly = Arrays.asList(args).contains("--mission-only");
        boolean manual = Arrays.asList(args).contains("--manual");
        boolean mailCampaign = Arrays.asList(args).contains("--mail-campaign-only");
        boolean partyHudLeader = Arrays.asList(args).contains("--party-hud-only")
                || Arrays.asList(args).contains("--party-mission-only");
        int exploreScene = 0;
        for (String arg : args)
            if (arg.startsWith("--scene="))
                try {
                    exploreScene = Integer.parseInt(arg.substring("--scene=".length()));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid --scene value: " + arg);
                }
        if (exploreOnly && exploreScene <= 0) throw new IllegalArgumentException("--explore-only needs --scene=<id>");
        boolean trainingOnly = exploreOnly
                || manual
                || mailCampaign
                || Arrays.asList(args).contains("--camp-progression-only")
                || Arrays.asList(args).contains("--camp-progression-return-only")
                || Arrays.asList(args).contains("--camp-story-only")
                || Arrays.asList(args).contains("--camp-story-return-only")
                || Arrays.asList(args).contains("--opening-tutorial-only")
                || Arrays.asList(args).contains("--opening-return-only")
                || Arrays.asList(args).contains("--tutorial-only")
                || Arrays.asList(args).contains("--tutorial-entry-only")
                || Arrays.asList(args).contains("--ready-room-only")
                || Arrays.asList(args).contains("--ready-room-mail-only")
                || Arrays.asList(args).contains("--ready-room-forge-only")
                || Arrays.asList(args).contains("--equipment-groups")
                || partyHudLeader
                || multiplayerOnly
                || !peer
                        && args.length == 4
                        && (args[3].equals("--items-only")
                                || (args[3].equals("--arsenal-blink-only") || args[3].equals("--arsenal-station-only"))
                                || args[3].equals("--boxes-only")
                                || args[3].equals("--town-dialogs-only")
                                || args[3].equals("--dialogue-only")
                                || args[3].equals("--training-only")
                                || args[3].equals("--health-only")
                                || args[3].equals("--movement-only")
                                || args[3].equals("--playability-only")
                                || args[3].equals("--rapid-only")
                                || args[3].equals("--admin-tools-only")
                                || args[3].equals("--depot-only")
                                || args[3].equals("--hazards-only")
                                || args[3].equals("--vortex-shield-only")
                                || args[3].equals("--mission-only"));
        if (exploreOnly || manual || missionOnly) {
            if (args.length < 4)
                throw new IllegalArgumentException("Use CheckCombatRendering.java to launch this fixture");
        } else if (partyHudLeader) {
            if (args.length < 4)
                throw new IllegalArgumentException("Use CheckCombatRendering.java to launch this fixture");
        } else if (args.length != ((trainingOnly || missionOnly) ? 4 : 3))
            throw new IllegalArgumentException("Use CheckCombatRendering.java to launch this fixture");
        System.setProperty("com.threerings.io.enumPolicy", "ORDINAL");
        // Override only this disposable process, before the native application is constructed.
        var configField = Class.forName("com.threerings.projectx.util.a").getDeclaredField("ceF");
        configField.setAccessible(true);
        Object config = configField.get(null);
        Field properties = field(config, "Ji");
        var copy = new Properties();
        copy.putAll((Properties) properties.get(config));
        copy.setProperty("server_host", "127.0.0.1");
        copy.setProperty("server_ports", args[0]);
        copy.setProperty("key.public", Files.readString(Path.of(args[1])).trim());
        properties.set(config, copy);
        // Native startup re-applies this preference after construction. This is
        // the launcher's disposable preferences root, never the owner's settings.
        com.threerings.projectx.client.ProjectXPrefs.setVSyncEnabled(false);
        var app = new ProjectXApp(
                peer ? "PeerPlayer" : "LanPlayer",
                "lan-test-password",
                false,
                Arrays.asList(args).contains("--opening-tutorial-only") ? null : peer ? "Peer-Knight" : "Town-Knight",
                null,
                null,
                null,
                null);
        app.setTitle(
                manual
                        ? "Tortodrone disposable manual session"
                        : peer
                                ? "Tortodrone disposable peer rendering check"
                                : "Tortodrone disposable combat rendering check");
        app.setVSyncEnabled(false);
        var probe = new CombatRenderingCheck(app, Path.of(args[2]), peer, trainingOnly);
        probe.dialogueOnly = !peer && args.length == 4 && args[3].equals("--dialogue-only");
        probe.campProgression = Arrays.asList(args).contains("--camp-progression-only");
        probe.campProgressionReturn = Arrays.asList(args).contains("--camp-progression-return-only");
        probe.campStory = probe.campProgression || Arrays.asList(args).contains("--camp-story-only");
        probe.campStoryReturn = Arrays.asList(args).contains("--camp-story-return-only");
        probe.exploreOnly = exploreOnly;
        probe.exploreScene = exploreScene;
        probe.exploreInteract = Arrays.asList(args).contains("--explore-interact");
        if (probe.exploreInteract) probe.exploreOnly = true;
        probe.exploreBreak = Arrays.asList(args).contains("--explore-break");
        if (probe.exploreBreak) probe.exploreOnly = true;
        probe.exploreRocket = Arrays.asList(args).contains("--explore-rocket");
        if (probe.exploreRocket) probe.exploreOnly = true;
        probe.exploreShell = Arrays.asList(args).contains("--explore-shell");
        if (probe.exploreShell) probe.exploreOnly = true;
        probe.exploreExit = Arrays.asList(args).contains("--explore-exit");
        if (probe.exploreExit) probe.exploreOnly = true;
        probe.missionOnly = missionOnly;
        probe.freshOpening = Arrays.asList(args).contains("--opening-tutorial-only");
        probe.tutorialOnly = probe.freshOpening || Arrays.asList(args).contains("--tutorial-only");
        probe.tutorialEntryOnly = probe.tutorialOnly || Arrays.asList(args).contains("--tutorial-entry-only");
        if (probe.tutorialOnly)
            probe.tutorialMap = org.tortodrone.resources.ContentManager.load(
                            Path.of(System.getProperty("appdir")).getParent())
                    .scenes()
                    .scene(398);
        probe.mailCampaign = mailCampaign;
        probe.readyRoomOnly = probe.mailCampaign
                || probe.campStory
                || probe.campStoryReturn
                || probe.campProgressionReturn
                || Arrays.asList(args).contains("--ready-room-only")
                || Arrays.asList(args).contains("--ready-room-mail-only")
                || Arrays.asList(args).contains("--ready-room-forge-only")
                || Arrays.asList(args).contains("--opening-return-only");
        probe.readyRoomMailOnly = probe.mailCampaign || Arrays.asList(args).contains("--ready-room-mail-only");
        probe.readyRoomForgeOnly = Arrays.asList(args).contains("--ready-room-forge-only");
        if (probe.campStory || probe.campStoryReturn || probe.campProgressionReturn) probe.readyRoomDestination = 217;
        probe.multiplayerOnly = multiplayerOnly;
        probe.sharedWorldOnly = sharedWorldOnly;
        probe.hazardsOnly = Arrays.asList(args).contains("--hazards-only");
        probe.boxesOnly = Arrays.asList(args).contains("--boxes-only");
        probe.itemsOnly = Arrays.asList(args).contains("--items-only");
        probe.depotOnly = Arrays.asList(args).contains("--depot-only");
        probe.townDialogsOnly = Arrays.asList(args).contains("--town-dialogs-only");
        probe.arsenalStationOnly = Arrays.asList(args).contains("--arsenal-station-only");
        probe.arsenalBlinkOnly = probe.arsenalStationOnly || Arrays.asList(args).contains("--arsenal-blink-only");
        probe.healthOnly = Arrays.asList(args).contains("--health-only");
        probe.movementOnly = Arrays.asList(args).contains("--movement-only");
        probe.playabilityOnly = Arrays.asList(args).contains("--playability-only");
        probe.rapidOnly = Arrays.asList(args).contains("--rapid-only");
        probe.adminToolsOnly = Arrays.asList(args).contains("--admin-tools-only");
        probe.partyHudOnly = Arrays.asList(args).contains("--party-hud-only");
        probe.partyMissionOnly = Arrays.asList(args).contains("--party-mission-only");
        probe.partyLobbyInvite = Arrays.asList(args).contains("--party-lobby-invite");
        for (String arg : args)
            if (arg.startsWith("--party-bots="))
                try {
                    probe.partyBots = Integer.parseInt(arg.substring("--party-bots=".length()));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid --party-bots value: " + arg);
                }
        if (probe.partyHudOnly) probe.deadline = System.nanoTime() + 1_500_000_000_000L;
        if (probe.partyMissionOnly) probe.deadline = System.nanoTime() + 1_500_000_000_000L;
        if (probe.rapidOnly) {
            probe.deadline = System.nanoTime() + 180_000_000_000L;
            probe.actions = RAPID_ACTIONS;
        }
        if (probe.adminToolsOnly) probe.deadline = System.nanoTime() + 180_000_000_000L;
        if (probe.playabilityOnly) probe.deadline = System.nanoTime() + 240_000_000_000L;
        probe.vortexShieldOnly = Arrays.asList(args).contains("--vortex-shield-only");
        probe.equipmentGroups = Arrays.asList(args).contains("--equipment-groups");
        if (probe.movementOnly) probe.actions = List.of(ACTIONS.getFirst(), ACTIONS.get(8));
        // One action per weapon class keeps the playability smoke under three minutes.
        if (probe.playabilityOnly) probe.actions = List.of(ACTIONS.get(0), ACTIONS.get(2), ACTIONS.get(4));
        if (manual) {
            // The owner's interactive session is the only fullscreen run. Persist the
            // stock display preference before startup so the client creates a real
            // fullscreen window instead of being resized after login.
            var screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice()
                    .getDisplayMode();
            int refresh = screen.getRefreshRate() > 0 ? screen.getRefreshRate() : 60;
            var mode = new com.threerings.opengl.util.DisplayMode(screen.getWidth(), screen.getHeight(), refresh);
            com.threerings.projectx.client.ProjectXPrefs.b(
                    new com.threerings.projectx.client.ProjectXPrefs.d(mode, true));
            // The constructor already read the old preference and queued its display mode,
            // so apply the interactive mode explicitly before the window exists.
            app.setDisplayMode(mode);
            System.out.println("MANUAL: fullscreen " + screen.getWidth() + "x" + screen.getHeight() + "@" + refresh);
            System.out.println(
                    "MANUAL: disposable client logged in as LanPlayer; close the game window to end the session");
            app.startup();
            return;
        }
        // Automated acceptance runs create a windowed client. Without a disposable
        // preference the stock client picks its largest available mode and opens
        // fullscreen, where a smaller game viewport is letterboxed with black bars.
        // The default is half the desktop at full height, docked to one side, so two
        // runs can share one screen without overlapping; see TORTODRONE_GFX_WINDOW.
        var desktopMode = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice()
                .getDisplayMode();
        var window = windowGeometry(desktopMode);
        probe.windowRequestX = window.x();
        probe.windowRequestY = window.y();
        if (window.width() > 0 && window.height() > 0) {
            var windowedMode = new com.threerings.opengl.util.DisplayMode(window.width(), window.height());
            probe.windowRequestWidth = windowedMode.width;
            probe.windowRequestHeight = windowedMode.height;
            System.out.println("WINDOW: requested " + window.width() + "x" + window.height()
                    + (window.x() < 0 ? " placed by the window manager" : " at " + window.x() + "," + window.y())
                    + " of " + desktopMode.getWidth() + "x" + desktopMode.getHeight()
                    + " (TORTODRONE_GFX_WINDOW=" + window.source() + ")");
            com.threerings.projectx.client.ProjectXPrefs.b(
                    new com.threerings.projectx.client.ProjectXPrefs.d(windowedMode, false));
            // ProjectXApp's constructor reads the preference and queues that display mode
            // before this process can write it, so replace the queued mode explicitly. This
            // makes the client create the windowed window from its first frame.
            app.setDisplayMode(windowedMode);
        } else System.out.println("WINDOW: the stock client chooses its own window (TORTODRONE_GFX_WINDOW=default)");
        probe.windowPinSize = window.width() > 0 && window.height() > 0;
        var timer = new Timer(true);
        var pending = new AtomicBoolean();
        timer.scheduleAtFixedRate(
                new TimerTask() {
                    public void run() {
                        if (pending.compareAndSet(false, true))
                            app.getRunQueue().postRunnable(() -> {
                                try {
                                    probe.tick();
                                } finally {
                                    pending.set(false);
                                }
                            });
                    }
                },
                50,
                40);
        try {
            app.startup();
        } finally {
            timer.cancel();
        }
        if (probe.failure != null) throw new AssertionError("Graphical combat acceptance failed", probe.failure);
        if (!probe.passed) throw new AssertionError("Graphical client exited before acceptance completed");
    }

    /** Stock character names reject single-letter parts, so party knights use number words. */
    private static String partyKnight(int index) {
        String part = switch (index) {
            case 1 -> "One";
            case 2 -> "Two";
            case 3 -> "Three";
            case 4 -> "Four";
            case 5 -> "Five";
            case 6 -> "Six";
            case 7 -> "Seven";
            case 8 -> "Eight";
            case 9 -> "Nine";
            case 10 -> "Ten";
            case 11 -> "Eleven";
            case 12 -> "Twelve";
            case 13 -> "Thirteen";
            case 14 -> "Fourteen";
            case 15 -> "Fifteen";
            case 16 -> "Sixteen";
            case 17 -> "Seventeen";
            case 18 -> "Eighteen";
            case 19 -> "Nineteen";
            case 20 -> "Twenty";
            default -> throw new IllegalArgumentException("No party knight name for " + index);
        };
        return "Hud-" + part;
    }

    private static void seed(Path data) throws Exception {
        try (var store = new AccountStore(data)) {
            int leaderWorld = 0;
            for (String user : List.of("LanPlayer", "PeerPlayer")) {
                store.create(user, "lan-test-password".toCharArray());
                char[] password = AccountStore.transform("lan-test-password".toCharArray());
                try {
                    var characters = store.authenticate(user, password).characters();
                    var knight = characters.create(new Knight(
                            0,
                            user.equals("LanPlayer") ? "Town-Knight" : "Peer-Knight",
                            "Gear/Helm/Spiral Sallet (Blue)",
                            "Gear/Armor/Spiral Culet (Blue)",
                            null,
                            null,
                            "Blue",
                            1,
                            2,
                            0,
                            0));
                    if (user.equals("LanPlayer"))
                        leaderWorld = characters.worldProfile(knight.name(), 1).worldId();
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
            // Shadow Beast is the one fully imported mission route, and the mission service checks
            // the knight's own rank before it reserves the shared instance. Start the party fixture
            // at that card's rank (3.2) so a private start exercises the route instead of failing
            // eligibility; the progress row stores rank*10 + subrank, like every saved profile.
            int leader = leaderWorld;
            new org.tortodrone.storage.Database(data, false).write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                    s.setString(1, "knight.progress." + leader + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
            store.grantItems("LanPlayer", "Town-Knight", "Gear/Shield/Grey Owlite Shield", 1, -1, -1);
            store.grantItems("LanPlayer", "Town-Knight", "Rarity/Spark of Life", 2, -1, -1);
            store.grantItems("LanPlayer", "Town-Knight", "Weapon/Bomb/Graviton Vortex", 1, -1, -1);
            for (String item : ACTIONS.stream().map(Action::weapon).distinct().toList())
                store.grantItems("LanPlayer", "Town-Knight", item, 1, -1, -1);
        }
    }
    /**
     * The rarity-2 armour the unbind case binds and frees. The native unbinder refuses rarity 0,
     * and the Spiral set is a base skin, so the trade target must be real star gear.
     */
    private static final String UNBIND_ARMOR = "Gear/Armor/Cobalt Armor";

    /**
     * Seed the {@code gftest} knight: one representative of every distinct weapon combat graph,
     * rank 32, a full-heat Proto Sword with three Cracked crystals, and every deployed battle
     * sprite at level 99 so all three skills are unlocked. The probe equips each case through the
     * native item and sprite services; nothing here is a normal-server feature.
     */
    private static void gftestSeed(Path data, Path planContent) throws Exception {
        seed(data);
        Path content = planContent != null
                ? planContent
                : data.toAbsolutePath().normalize().getParent().resolve("content");
        var grants = new ArrayList<String>();
        for (var weapon : GfTestPlan.weapons(content, false))
            if (!weapon.skipped()) grants.add(String.valueOf(weapon.data().get("item")));
        grants.addAll(List.of(
                "Gear/Armor/Spiral Culet (Blue)", "Gear/Shield/Proto Shield", "Gear/Shield/Defender", UNBIND_ARMOR));
        var spriteConfigs = new ArrayList<String>();
        for (var sprite : GfTestPlan.sprites(content, true)) {
            String config = String.valueOf(sprite.data().get("config"));
            if (!spriteConfigs.contains(config)) spriteConfigs.add(config);
        }
        char[] password = AccountStore.transform("lan-test-password".toCharArray());
        try (var store = new AccountStore(data)) {
            store.setGameMaster("LanPlayer", true);
            store.setCurrency(
                    "LanPlayer", "Town-Knight", org.tortodrone.core.character.Currency.CROWNS, 100000, -1, -1);
            store.setCurrency(
                    "LanPlayer", "Town-Knight", org.tortodrone.core.character.Currency.ENERGY, 100000, -1, -1);
            for (String config : grants) store.grantItems("LanPlayer", "Town-Knight", config, 1, -1, -1);
            // The native trade cases consume real ingredients and unbind a real bound armour
            // piece, so the disposable profile is seeded with exactly those stock definitions.
            store.grantItems("LanPlayer", "Town-Knight", "Material/Blast Powder", 2, -1, -1);
            store.grantItems("LanPlayer", "Town-Knight", "Mineral/Inventory/Luminite", 10, -1, -1);
            var profile = store.worldProfile("LanPlayer", "Town-Knight");
            var sword = profile.items().stream()
                    .filter(i -> i.config().equals("Weapon/Sword/Proto Sword"))
                    .findFirst()
                    .orElseThrow();
            var boundArmor = profile.items().stream()
                    .filter(i -> i.config().equals(UNBIND_ARMOR))
                    .findFirst()
                    .orElseThrow();
            store.itemModifiers(
                    "LanPlayer",
                    "Town-Knight",
                    sword.id(),
                    new org.tortodrone.character.ItemModifiers(0, 1f, List.of()),
                    -1,
                    -1,
                    profile.revision());
            new org.tortodrone.storage.Database(data, false).write(c -> {
                try (var s =
                        c.prepareStatement("UPDATE inventory_items SET bound=1, bind_on_equip=0, equipped_slot=NULL"
                                + " WHERE world_id=? AND item_id=?")) {
                    s.setInt(1, profile.worldId());
                    s.setLong(2, boundArmor.id());
                    s.executeUpdate();
                }
                return null;
            });
            store.grantItems("LanPlayer", "Town-Knight", "Rarity/Fire Crystal/Cracked", 3, -1, -1);
            new org.tortodrone.storage.Database(data, false).write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                    s.setString(1, "knight.progress." + profile.worldId() + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
        }
        try (var store = new AccountStore(data)) {
            try {
                var account = store.authenticate("LanPlayer", password);
                var town = account.characters().services().town(store.townRules());
                int knight = account.characters().roster().getFirst().id();
                for (String config : spriteConfigs) {
                    // Stock create-sprite tool, then equip it so the GM level setter addresses it.
                    var created = town.adminSprite(
                                    account.id(),
                                    knight,
                                    account.authRevision(),
                                    7,
                                    List.of(new org.tortodrone.core.wire.ConfigReference(config, Map.of())))
                            .profile();
                    int sprite = created.town().sprites().stream()
                            .filter(s -> s.config().equals(config))
                            .findFirst()
                            .orElseThrow()
                            .id();
                    town.sprite(account.id(), knight, account.authRevision(), 4, List.of(sprite), true);
                    town.adminSprite(account.id(), knight, account.authRevision(), 45, List.of(99));
                }
            } finally {
                Arrays.fill(password, '\0');
            }
        }
    }

    /** The Ready Room forge scenario needs one fully heated weapon and spare fire crystals. */
    private static void forgeSeed(Path data) throws Exception {
        var content = org.tortodrone.resources.ContentManager.load(
                data.toAbsolutePath().normalize().getParent());
        char[] password = AccountStore.transform("lan-test-password".toCharArray());
        try (var store = new AccountStore(data, false, content.items(), content.town())) {
            try {
                var account = store.authenticate("LanPlayer", password);
                var profile = account.characters().worldProfile("Town-Knight", 1);
                long sword = profile.items().stream()
                        .filter(i -> i.config().equals("Weapon/Sword/Proto Sword"))
                        .findFirst()
                        .orElseThrow()
                        .id();
                new org.tortodrone.storage.Database(data, false)
                        .itemModifiers(
                                "LanPlayer",
                                "Town-Knight",
                                account.id(),
                                profile.worldId(),
                                profile.revision(),
                                sword,
                                new org.tortodrone.character.ItemModifiers(0, 1f, List.of()),
                                content.items(),
                                content.town());
                store.grantItems(
                        "LanPlayer", "Town-Knight", "Rarity/Fire Crystal/Cracked", 5, account.id(), profile.worldId());
            } finally {
                Arrays.fill(password, '\0');
            }
        }
    }

    private record EquipmentGroup(
            String name, String item, int slot, int flags, int held, int activity, boolean projectile) {}

    private static final List<EquipmentGroup> EQUIPMENT_GROUPS = List.of(
            new EquipmentGroup("armor-normal", "Gear/Armor/Spiral Culet (Blue)", 1, 0, 300, 0, false),
            new EquipmentGroup("armor-dual", "Gear/Armor/Wolver Coat", 1, 0, 300, 0, false),
            new EquipmentGroup("armor-status", "Gear/Armor/Vog Cub Coat", 1, 0, 300, 0, false),
            new EquipmentGroup(
                    "shield-defense",
                    "Gear/Shield/Proto Shield",
                    2,
                    InputBits.DEFEND,
                    700,
                    KnightCombat.DEFENSE,
                    false),
            new EquipmentGroup(
                    "shield-bash", "Gear/Shield/Defender", 2, InputBits.SHIELD_BASH, 120, KnightCombat.BASH, false),
            new EquipmentGroup(
                    "shield-buckler",
                    "Gear/Shield/Swiftstrike Buckler",
                    2,
                    InputBits.SHIELD_BASH,
                    120,
                    KnightCombat.BASH,
                    false),
            new EquipmentGroup("sword-three-hit-charge", SWORD, 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, false),
            new EquipmentGroup(
                    "sword-heavy-charge",
                    "Weapon/Sword/Troika",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    false),
            // Cutter's ghost damage actors have a one-millisecond fuse, like the
            // native Dud. Their visible charge is an animation, not projectile flight.
            new EquipmentGroup(
                    "sword-five-hit-charge",
                    "Weapon/Sword/Cutter",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    false),
            new EquipmentGroup(
                    "sword-saber-charge",
                    "Weapon/Sword/Flourish",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    false),
            new EquipmentGroup(
                    "sword-rocket-charge",
                    "Weapon/Sword/Rocket Hammer 3",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    false),
            new EquipmentGroup(
                    "sword-status-charge",
                    "Weapon/Sword/Combuster",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new EquipmentGroup("gun-simple", GUN, 6, InputBits.ACTION, 120, KnightCombat.NORMAL, true),
            new EquipmentGroup(
                    "gun-heavy-charge", "Weapon/Handgun/Magnus", 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup("gun-needle-charge", NEEDLE, 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup(
                    "gun-pulse-charge", "Weapon/Handgun/Pulsar", 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup(
                    "gun-alchemer-charge",
                    "Weapon/Handgun/Voltech Alchemer Mk II",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new EquipmentGroup(
                    "gun-tortofist-charge",
                    "Weapon/Handgun/Tortafist/Grand Tortofist",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new EquipmentGroup("bomb-charge-only", BOMB, 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup(
                    "bomb-shard", "Weapon/Bomb/Crystal Bomb", 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup(
                    "bomb-chemical",
                    "Weapon/Bomb/Fiery Vaporizer",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new EquipmentGroup(
                    "bomb-relic", "Weapon/Bomb/Electron Bomb", 6, InputBits.ACTION, 4000, KnightCombat.CHARGED, true),
            new EquipmentGroup(
                    "bomb-vortex",
                    "Weapon/Bomb/Graviton Vortex",
                    6,
                    InputBits.ACTION,
                    4000,
                    KnightCombat.CHARGED,
                    true),
            new EquipmentGroup(
                    "sprite-drakon", "Drakon", -1, InputBits.SPRITE_SKILL_1, 120, TownMovement.SPRITE_COMMAND, true),
            new EquipmentGroup(
                    "sprite-maskeraith",
                    "Maskeraith",
                    -1,
                    InputBits.SPRITE_SKILL_1,
                    120,
                    TownMovement.SPRITE_COMMAND,
                    true),
            new EquipmentGroup(
                    "sprite-seraphynx-aura",
                    "Seraphynx",
                    -1,
                    InputBits.SPRITE_SKILL_3,
                    120,
                    TownMovement.SPRITE_COMMAND,
                    false));

    /** Armor and shield slots the rapid smoke equips without an action press. */
    private static final List<EquipmentGroup> RAPID_EQUIPMENT = List.of(
            new EquipmentGroup("armor-normal", "Gear/Armor/Spiral Culet (Blue)", 1, 0, 0, 0, false),
            new EquipmentGroup("armor-dual", "Gear/Armor/Wolver Coat", 1, 0, 0, 0, false),
            new EquipmentGroup("armor-status", "Gear/Armor/Vog Cub Coat", 1, 0, 0, 0, false),
            new EquipmentGroup("shield-proto", "Gear/Shield/Proto Shield", 2, 0, 0, 0, false),
            new EquipmentGroup("shield-defender", "Gear/Shield/Defender", 2, 0, 0, 0, false),
            new EquipmentGroup("shield-buckler", "Gear/Shield/Swiftstrike Buckler", 2, 0, 0, 0, false));

    /** Battle sprites and the native skill flags that trigger each one. */
    private static final List<EquipmentGroup> RAPID_SPRITES = List.of(
            new EquipmentGroup(
                    "sprite-drakon", "Drakon", -1, InputBits.SPRITE_SKILL_1, 120, TownMovement.SPRITE_COMMAND, true),
            new EquipmentGroup(
                    "sprite-maskeraith",
                    "Maskeraith",
                    -1,
                    InputBits.SPRITE_SKILL_1,
                    120,
                    TownMovement.SPRITE_COMMAND,
                    true),
            new EquipmentGroup(
                    "sprite-seraphynx-aura",
                    "Seraphynx",
                    -1,
                    InputBits.SPRITE_SKILL_3,
                    120,
                    TownMovement.SPRITE_COMMAND,
                    false));

    private static void seedEquipment(Path data) throws Exception {
        try (var store = new AccountStore(data)) {
            store.setGameMaster("LanPlayer", true);
            for (var group : EQUIPMENT_GROUPS)
                if (group.slot >= 0) {
                    if (store.worldProfile("LanPlayer", "Town-Knight").items().stream()
                            .noneMatch(i -> i.config().equals(group.item)))
                        store.grantItems("LanPlayer", "Town-Knight", group.item, 1, -1, -1);
                    var profile = store.worldProfile("LanPlayer", "Town-Knight");
                    var item = profile.items().stream()
                            .filter(i -> i.config().equals(group.item))
                            .findFirst()
                            .orElseThrow();
                    int levels = store.townRules().gear().gear(item.config()).levels();
                    store.itemModifiers(
                            "LanPlayer",
                            "Town-Knight",
                            item.id(),
                            new org.tortodrone.character.ItemModifiers(Math.max(0, levels - 1), 0, List.of()),
                            -1,
                            -1,
                            profile.revision());
                }
            char[] password = AccountStore.transform("lan-test-password".toCharArray());
            try {
                var account = store.authenticate("LanPlayer", password);
                var town = account.characters().services().town(store.townRules());
                int knight = account.characters().roster().getFirst().id();
                for (String config : List.of("Drakon", "Maskeraith", "Seraphynx")) {
                    // Current client: ProjectXAdminMarshaller.a(ConfigReference, callback) is 7,
                    // the stock create-sprite tool.
                    var created = town.adminSprite(
                                    account.id(),
                                    knight,
                                    account.authRevision(),
                                    7,
                                    List.of(new org.tortodrone.core.wire.ConfigReference(config, Map.of())))
                            .profile();
                    int id = created.town().sprites().stream()
                            .filter(s -> s.config().equals(config))
                            .findFirst()
                            .orElseThrow()
                            .id();
                    town.sprite(account.id(), knight, account.authRevision(), 4, List.of(id), true);
                    town.adminSprite(account.id(), knight, account.authRevision(), 45, List.of(99));
                }
            } finally {
                Arrays.fill(password, '\0');
            }
        }
    }

    private Path groupRoot() {
        return peer ? output.getParent() : output;
    }

    /** Requested client window geometry, and the {@code TORTODRONE_GFX_WINDOW} value behind it. */
    private record WindowGeometry(int width, int height, int x, int y, String source) {}

    /**
     * Window geometry for an automated run. The default leaves it to the stock client, whose own
     * windowed default is 1024x600 and which the window manager presents as a normal floating
     * window; that is exactly what the first graphical runs looked like. Two clients on one
     * desktop then need {@code TORTODRONE_GFX_WINDOW} to move them apart: {@code left},
     * {@code right}, {@code center} (let the window manager place it), {@code half} (half the
     * desktop width at full height) or an exact {@code <width>x<height>[+<x>+<y>]} in desktop
     * pixels. Every value except the default also pins the size so captures stay comparable.
     */
    private static WindowGeometry windowGeometry(java.awt.DisplayMode desktop) {
        String spec = System.getenv("TORTODRONE_GFX_WINDOW");
        String value = spec == null || spec.isBlank() ? "default" : spec.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.equals("default")) return new WindowGeometry(0, 0, -1, -1, "default");
        int half = desktop.getWidth() / 2;
        // Half the desktop keeps the whole viewport visible without filling the screen, and the
        // stock 1024x600 minimum keeps the HUD readable on smaller displays.
        int anyWidth = Math.max(1024, half), anyHeight = Math.max(600, desktop.getHeight() / 2);
        switch (value) {
            case "left":
                return new WindowGeometry(anyWidth, anyHeight, 0, 0, "left");
            case "right":
                return new WindowGeometry(anyWidth, anyHeight, desktop.getWidth() - anyWidth, 0, "right");
            case "center":
                return new WindowGeometry(anyWidth, anyHeight, -1, -1, "center");
            case "half":
                return new WindowGeometry(half, desktop.getHeight(), 0, 0, "half");
            default:
                break;
        }
        var match = java.util.regex.Pattern.compile("(\\d+)x(\\d+)(?:\\+(\\d+)\\+(\\d+))?")
                .matcher(value);
        if (!match.matches())
            throw new IllegalArgumentException(
                    "Invalid TORTODRONE_GFX_WINDOW (left|right|center|<width>x<height>[+<x>+<y>]): " + spec);
        int width = Integer.parseInt(match.group(1)), height = Integer.parseInt(match.group(2));
        if (width < 320 || height < 240 || width > desktop.getWidth() || height > desktop.getHeight())
            throw new IllegalArgumentException("TORTODRONE_GFX_WINDOW does not fit the desktop: " + spec);
        int x = match.group(3) == null ? -1 : Integer.parseInt(match.group(3));
        int y = match.group(4) == null ? -1 : Integer.parseInt(match.group(4));
        if (x >= 0 && (x + width > desktop.getWidth() || y + height > desktop.getHeight()))
            throw new IllegalArgumentException("TORTODRONE_GFX_WINDOW sits outside the desktop: " + spec);
        return new WindowGeometry(width, height, x, y, value);
    }

    private boolean groupActivity, groupProjectile, groupOwnCaptured;
    private boolean groupOrigin;
    private float groupOriginX, groupOriginY;
    private int groupPeerIndex = -1;

    private void equipmentGroupsTick(View view, long now) throws Exception {
        Path root = groupRoot();
        if (peer && !Files.exists(output.resolve("peer-ready"))) Files.writeString(output.resolve("peer-ready"), "");
        if (stage == 0) {
            GLFW.glfwSetWindowSize(app.getWindow(), 960, 720);
            app.Hf().bn(294);
            stage = 1;
            started = now;
            return;
        }
        if (view.sceneId() != 294) return;
        var remote = authoritative.values().stream()
                .filter(a -> a instanceof Dungeoneer && a.vP() != app.Dp().pawnId)
                .findFirst()
                .orElse(null);
        if (remote == null) {
            if (stage > 1 && now - started > 10_000_000_000L)
                throw new AssertionError("Second knight left the grouped Training scenario");
            return;
        }
        if (view.PO().acU().vP() != app.Dp().pawnId)
            throw new AssertionError("Camera ownership changed to the second knight");
        if (peer) {
            var own = view.PO().acU();
            float dx = remote.tQ().x - own.tQ().x, dy = remote.tQ().y - own.tQ().y;
            moveToward(view, dx, dy, Math.hypot(dx, dy) > 3);
            if (Files.exists(root.resolve("groups-complete"))) {
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: second stock knight observed every equipment group in the shared Training Hall");
                app.shutdown();
                return;
            }
            if (!Files.exists(root.resolve("group-current"))) return;
            int current = Integer.parseInt(
                    Files.readString(root.resolve("group-current")).trim());
            if (current != groupPeerIndex) {
                groupPeerIndex = current;
                groupActivity = groupProjectile = false;
                previousActors.clear();
                previousActors.addAll(authoritative.keySet());
            }
            var group = EQUIPMENT_GROUPS.get(current);
            var sprite = view.gk(remote.vP());
            if (((Dungeoneer) remote).amN() == group.activity
                    && sprite != null
                    && sprite.acL().isVisible()
                    && (group.activity == 0 || activityPlaying(sprite, group.activity))) {
                if (!groupActivity)
                    System.out.println("OBSERVED ACTIVITY: " + current + " " + group.name + " " + group.activity);
                groupActivity = true;
            }
            for (var actor : authoritative.values())
                if (!previousActors.contains(actor.vP())
                        && !(actor instanceof Dungeoneer)
                        && (actor.PF().getName().startsWith("Bullet/")
                                || actor.PF().getName().startsWith("Bomb/"))) {
                    var rendered = view.gk(actor.vP());
                    if (rendered != null
                            && rendered.acL().isVisible()
                            && rendered.acL().getConfig() != null) groupProjectile = true;
                }
            if (group.slot == -1) {
                var pet = authoritative.values().stream()
                        .filter(a -> a instanceof com.threerings.projectx.dungeon.data.actor.SpriteActor p
                                && p.amN() == InputBits.spriteSkill(group.flags))
                        .findFirst()
                        .orElse(null);
                if (pet == null
                        || view.gk(pet.vP()) == null
                        || view.gk(pet.vP()).acL().getConfig() == null) return;
                int[] recharge = (int[]) field(pet, "_nextSkill").get(pet);
                if (recharge[0] != recharge[1] || recharge[1] != recharge[2])
                    throw new AssertionError("Sprite shared cooldown differs between slots");
            }
            if (groupActivity
                    && (!group.projectile || groupProjectile)
                    && !Files.exists(root.resolve("group-seen-" + current))) {
                capture("group-" + current + "-" + group.name);
                Files.writeString(root.resolve("group-seen-" + current), "");
                System.out.println("CHECK: remote group " + current + " " + group.name + " activity=" + group.activity
                        + " projectile=" + groupProjectile);
            }
            return;
        }
        if (index == EQUIPMENT_GROUPS.size()) {
            capture("groups-complete");
            finishImages();
            Files.writeString(root.resolve("groups-complete"), "");
            passed = done = true;
            System.out.println(
                    "PASS: two stock knights in Training Hall; " + index
                            + " armor/shield/sword/gun/bomb/sprite groups, leveled equipment, native animations and replicated projectiles");
            app.shutdown();
            return;
        }
        var group = EQUIPMENT_GROUPS.get(index);
        if (stage == 1) {
            var position = view.PO().acU().tQ();
            if (!groupOrigin) {
                groupOrigin = true;
                groupOriginX = position.x;
                groupOriginY = position.y + 2;
            }
            float dx = groupOriginX - position.x, dy = groupOriginY - position.y;
            moveToward(view, dx, dy, Math.hypot(dx, dy) > .4);
            if (Math.hypot(dx, dy) > .4) return;
            equip = new Confirm();
            if (group.slot < 0) {
                int id = 0;
                for (var sprite : app.Dp().sprites) if (sprite.PF().getName().equals(group.item)) id = sprite.vP();
                if (id == 0) throw new AssertionError("Missing seeded sprite " + group.item);
                app.Hb().bY(com.threerings.projectx.sprites.a.a.class).o(id, equip);
            } else {
                long id = 0;
                for (var item : app.Dp().items) if (item.c(app).getName().equals(group.item)) id = item.acC();
                if (id == 0) throw new AssertionError("Missing seeded item " + group.item);
                app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, group.slot, equip);
            }
            started = now;
            stage = 2;
            return;
        }
        if (stage == 2) {
            if (!equip.done) return;
            if (equip.reason != null) throw new AssertionError(group.name + ": " + equip.reason);
            var own = (Dungeoneer) view.PO().acU();
            if (own.amN() != 0) return;
            if (group.slot == 6) {
                var weapon = (Item) field(own, "_weapon").get(own);
                var rendered = (Item) field(view.PO().implementation(), "_weapon")
                        .get(view.PO().implementation());
                if (weapon == null
                        || rendered == null
                        || !weapon.c(app).getName().equals(group.item)
                        || !rendered.c(app).getName().equals(group.item)) return;
            }
            if (group.slot < 0) {
                var pet = authoritative.values().stream()
                        .filter(a -> a instanceof com.threerings.projectx.dungeon.data.actor.SpriteActor)
                        .findFirst()
                        .orElse(null);
                if (pet == null) return;
                int[] cooldown = (int[]) field(pet, "_nextSkill").get(pet);
                if (cooldown[0] > lastStamp) return;
            }
            Files.writeString(root.resolve("group-current.tmp"), Integer.toString(index));
            Files.move(
                    root.resolve("group-current.tmp"),
                    root.resolve("group-current"),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            previousActors.clear();
            previousActors.addAll(authoritative.keySet());
            moveNorth(view, false);
            groupOwnCaptured = false;
            released = false;
            started = now;
            flags(view, group.flags);
            stage = 3;
            System.out.println("GROUP: " + index + " " + group.name);
            return;
        }
        if (stage == 3) {
            int elapsed = (int) ((now - started) / 1_000_000);
            if (!released && elapsed >= group.held) {
                flags(view, 0);
                released = true;
            }
            // The controlling advancer predicts and reconciles its activity before
            // the sprite tick. Its transient actor value can miss an animation
            // sample; the peer separately asserts the exact native activity/animation.
            if (!groupOwnCaptured
                    && elapsed >= 200
                    && view.PO().acL().isVisible()
                    && view.PO().acL().getConfig() != null) {
                capture("group-" + index + "-" + group.name);
                groupOwnCaptured = true;
            }
            if (elapsed > group.held + 2200
                    && released
                    && groupOwnCaptured
                    && Files.exists(root.resolve("group-seen-" + index))) {
                flags(view, 0);
                index++;
                stage = 1;
                started = now;
                return;
            }
            if (elapsed > group.held + 10000)
                throw new AssertionError("Equipment group was not rendered by both knights: " + group.name + " local="
                        + groupOwnCaptured + " peer=" + Files.exists(root.resolve("group-seen-" + index)));
        }
    }

    private static void seedBoxes(Path data) throws Exception {
        // Seed only this disposable account; use the shipped approximation tables unchanged.
        try (var store = new AccountStore(data)) {
            for (String item : List.of(
                    "Upgrade/Lockbox",
                    "Upgrade/Lockboxes/Slime/000",
                    "Upgrade/Prize Box/Surge Prize Box",
                    "Upgrade/Prize Box/Almire Furniture Box",
                    "Upgrade/Prize Box/Disguise Prize Box",
                    "Upgrade/Prize Box/Dark Harvest Prize Box, Complete",
                    "Ticket/Keys/Silver Key",
                    "Ticket/Keys/Slime Key"))
                store.grantItems(
                        "LanPlayer", "Town-Knight", item, item.equals("Ticket/Keys/Silver Key") ? 3 : 2, -1, -1);
        }
    }

    private int boxIndex, boxBefore, silverBefore, slimeBefore;
    private Map<Long, Integer> boxInventoryBefore;
    private boolean boxCancelled, boxActivitySeen, boxActorCaptured;
    private com.threerings.opengl.gui.aD boxArsenal;
    private com.threerings.projectx.item.client.F boxMenu;
    private Object boxWindow;
    private static final String[] BOX_ITEMS = {
        "Upgrade/Lockbox",
        "Upgrade/Lockboxes/Slime/000",
        "Upgrade/Lockboxes/Slime/000",
        "Upgrade/Prize Box/Surge Prize Box",
        "Upgrade/Prize Box/Almire Furniture Box",
        "Upgrade/Prize Box/Disguise Prize Box",
        "Upgrade/Prize Box/Dark Harvest Prize Box, Complete"
    };
    private static final String[] BOX_ACTIONS = {"unlock_0", "unlock_0", "unlock_1", "open", "open", "open", "open"};

    private void boxesTick(long now) throws Exception {
        if (stage == 0) {
            var arsenal = new com.threerings.projectx.item.client.ArsenalPanel(app);
            boxArsenal = new com.threerings.opengl.gui.aD(app, null);
            // Retail contains a class and a package both named gui.d; resolve its layout by name.
            boxArsenal
                    .getClass()
                    .getMethod("setLayoutManager", Class.forName("com.threerings.opengl.gui.d.g"))
                    .invoke(
                            boxArsenal,
                            Class.forName("com.threerings.opengl.gui.d.c")
                                    .getConstructor()
                                    .newInstance());
            boxArsenal.add(
                    arsenal,
                    Class.forName("com.threerings.opengl.gui.d.c")
                            .getField("CENTER")
                            .get(null));
            app.getRoot().addWindow(boxArsenal, false);
            boxArsenal.pack();
            boxArsenal.center();
            arsenal.e(com.threerings.projectx.item.data.ItemCodes.Group.UPGRADE);
            started = now;
            stage = 70;
            return;
        }
        String config = BOX_ITEMS[boxIndex];
        if (stage == 70 && now - started > 1_000_000_000L) {
            Item item = null;
            for (var candidate : app.Dp().items)
                if (candidate.c(app).getName().equals(config)) {
                    item = candidate;
                    break;
                }
            if (item == null) throw new AssertionError("Missing fixture box: " + config);
            boxActivitySeen = boxActorCaptured = false;
            boxBefore = itemCount(config);
            silverBefore = itemCount("Ticket/Keys/Silver Key");
            slimeBefore = itemCount("Ticket/Keys/Slime Key");
            boxInventoryBefore = boxInventory();
            boxMenu = new com.threerings.projectx.item.client.F(app, boxArsenal, item);
            boxMenu.c(220, 220, false);
            capture("box-" + boxIndex + "-arsenal-menu");
            boxMenu.n(BOX_ACTIONS[boxIndex], null);
            started = now;
            stage = 71;
            return;
        }
        if (stage == 71 && now - started > 1_000_000_000L) {
            for (int n = 0; n < app.getRoot().getWindowCount(); n++) {
                var confirm = app.getRoot().getWindow(n);
                if (confirm == null) continue;
                java.lang.reflect.Field cancelButton;
                try {
                    cancelButton = field(confirm, "awJ");
                } catch (NoSuchFieldException otherWindow) {
                    continue;
                }
                capture("box-" + boxIndex + "-confirmation");
                if (boxIndex == 0 && !boxCancelled) {
                    ((com.threerings.opengl.gui.e) cancelButton.get(confirm)).doClick();
                    boxCancelled = true;
                    started = now;
                    stage = 74;
                    return;
                }
                ((com.threerings.opengl.gui.e) field(confirm, "aAN").get(confirm)).doClick();
                started = now;
                stage = 72;
                return;
            }
            // A native preference may suppress subsequent confirmations in this disposable process.
            for (int n = 0; n < app.getRoot().getWindowCount(); n++)
                if (app.getRoot().getWindow(n) != null) {
                    started = now;
                    stage = 72;
                    return;
                }
        }
        if (stage == 74 && now - started > 1_000_000_000L) {
            if (itemCount(config) != boxBefore
                    || itemCount("Ticket/Keys/Silver Key") != silverBefore
                    || !boxInventory().equals(boxInventoryBefore))
                throw new AssertionError("Cancelled opening changed inventory");
            boxMenu.n(BOX_ACTIONS[boxIndex], null);
            started = now;
            stage = 71;
            return;
        }
        if (stage == 72) {
            var own = authoritative.get(app.Dp().pawnId);
            if (!boxActivitySeen
                    && own instanceof com.threerings.projectx.data.actor.Knight knight
                    && knight.amN() == 265) {
                var references = knight.cc(List.class);
                if (references == null
                        || references.size() < 2
                        || !((com.threerings.config.ConfigReference<?>) references.getFirst())
                                .getName()
                                .equals(config)) throw new AssertionError("Opening actor lacks box/reward references");
                boxActivitySeen = true;
            }
            if (boxActivitySeen && !boxActorCaptured && now - started > 4_000_000_000L) {
                capture("box-" + boxIndex + "-opening-actor");
                boxActorCaptured = true;
            }
            boxWindow = null;
            for (int n = 0; n < app.getRoot().getWindowCount(); n++) {
                var candidate = app.getRoot().getWindow(n);
                if (candidate == null) continue;
                try {
                    field(candidate, "bJX");
                    boxWindow = candidate;
                } catch (NoSuchFieldException otherWindow) {
                }
            }
            if (boxWindow == null || now - started < 10_000_000_000L) return;
            if (!boxActivitySeen) throw new AssertionError("Native actor opening animation was never published");
            var prizes = (List<?>) field(boxWindow, "bJX").get(boxWindow);
            if (prizes == null || prizes.isEmpty() || boxIndex == 3 && prizes.size() < 2)
                throw new AssertionError(
                        "Native opening result did not resolve awarded IDs and the guaranteed Surge bundle");
            int awarded = 0;
            for (Object raw : prizes) {
                var prize = (com.google.common.collect.Multiset.Entry<?>) raw;
                Long id = (Long) prize.getElement();
                var held = app.Dp().items.f(id);
                if (held == null || held.getCount() != boxInventoryBefore.getOrDefault(id, 0) + prize.getCount())
                    throw new AssertionError("Native reveal differs from committed inventory delta");
                if (boxIndex == 4 && !(held instanceof com.threerings.projectx.item.data.FurniItem))
                    throw new AssertionError("Furniture box returned a different subtype");
                awarded += prize.getCount();
            }
            if (boxIndex == 5
                    && prizes.stream()
                            .map(e -> app.Dp().items.f((Long)
                                    ((com.google.common.collect.Multiset.Entry<?>) e).getElement()))
                            .noneMatch(i -> i.acG() != null && i.acG() > System.currentTimeMillis()))
                throw new AssertionError("Disguise bundle lacks persisted native expiration");
            int silverSpent = boxIndex == 0 || boxIndex == 2 ? 1 : 0, slimeSpent = boxIndex == 1 ? 1 : 0;
            if (itemCount(config) != boxBefore - 1
                    || itemCount("Ticket/Keys/Silver Key") != silverBefore - silverSpent
                    || itemCount("Ticket/Keys/Slime Key") != slimeBefore - slimeSpent
                    || boxInventory().values().stream()
                                    .mapToInt(Integer::intValue)
                                    .sum()
                            != boxInventoryBefore.values().stream()
                                            .mapToInt(Integer::intValue)
                                            .sum()
                                    - 1
                                    - silverSpent
                                    - slimeSpent
                                    + awarded) throw new AssertionError("Opening consumed or rewarded the wrong items");
            capture("box-" + boxIndex + "-native-reward");
            if (boxWindow instanceof com.threerings.opengl.gui.aD window) window.dismiss();
            boxWindow = null;
            boxMenu.dismiss();
            if (++boxIndex == BOX_ITEMS.length) {
                boxArsenal.dismiss();
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: unchanged Arsenal menu, cancel/confirm, Silver Lockbox, both Slime key choices, keyless Prize Boxes including Dark Harvest, scene-owned opening animations and native reward windows with multi-item Surge/Disguise bundles, furniture and timed rewards");
                app.shutdown();
                return;
            }
            started = now;
            stage = 70;
        }
    }

    private Map<Long, Integer> boxInventory() {
        var result = new HashMap<Long, Integer>();
        for (var item : app.Dp().items) result.put(item.acC(), item.getCount());
        return result;
    }

    private static final String[] ITEM_ACTIONS = {
        "Usable/Fireworks/Small/Small Fireworks, Amber",
        "Usable/Fireworks/Medium/Medium Fireworks, Amber",
        "Usable/Fireworks/Large/Large Fireworks, Amber",
        "Usable/Jar O Fireflies",
        "Usable/Confetti"
    };
    private int itemActionIndex, itemBefore;
    private boolean itemAnimationSeen, itemEffectSeen, itemCaptured, itemWindowClosed;

    private void itemsTick(View view, long now) throws Exception {
        if (stage == 0) {
            GLFW.glfwFocusWindow(app.getWindow());
            started = now;
            stage = 90;
            return;
        }
        String config = ITEM_ACTIONS[itemActionIndex];
        if (stage == 90 && now - started > 1_000_000_000L) {
            var arsenal = new com.threerings.projectx.item.client.ArsenalPanel(app);
            boxArsenal = new com.threerings.opengl.gui.aD(app, null);
            boxArsenal
                    .getClass()
                    .getMethod("setLayoutManager", Class.forName("com.threerings.opengl.gui.d.g"))
                    .invoke(
                            boxArsenal,
                            Class.forName("com.threerings.opengl.gui.d.c")
                                    .getConstructor()
                                    .newInstance());
            boxArsenal.add(
                    arsenal,
                    Class.forName("com.threerings.opengl.gui.d.c")
                            .getField("CENTER")
                            .get(null));
            app.getRoot().addWindow(boxArsenal, false);
            boxArsenal.pack();
            boxArsenal.center();
            arsenal.e(com.threerings.projectx.item.data.ItemCodes.Group.UPGRADE);
            flags(view, InputBits.UI_WINDOW);
            started = now;
            stage = 91;
            return;
        }
        if (stage == 91 && now - started > 500_000_000L) {
            var item = app.Dp().items.f(findItemId(config));
            itemBefore = itemCount(config);
            boxMenu = new com.threerings.projectx.item.client.F(app, boxArsenal, item);
            boxMenu.c(220, 220, false);
            capture("item-" + itemActionIndex + "-arsenal-use");
            itemAnimationSeen = itemEffectSeen = itemCaptured = itemWindowClosed = false;
            boxMenu.n("use", null);
            flags(view, 0);
            started = now;
            stage = 92;
            return;
        }
        if (stage == 92) {
            if (!itemWindowClosed && now - started > 150_000_000L) {
                boxArsenal.dismiss();
                itemWindowClosed = true;
                return;
            }
            var own = authoritative.get(app.Dp().pawnId);
            if (own instanceof com.threerings.projectx.data.actor.Knight knight && knight.amN() == 267) {
                itemAnimationSeen = true;
                if (itemWindowClosed && !itemCaptured && activityPlaying(view.gk(own.vP()), 267)) {
                    capture("item-" + itemActionIndex + "-animation");
                    itemCaptured = true;
                }
            }
            if (now - started > 3_000_000_000L) {
                if (!itemAnimationSeen
                        || !itemCaptured
                        || itemActionIndex < 4 && !itemEffectSeen
                        || itemCount(config) != itemBefore - 1)
                    throw new AssertionError(
                            "Native item use failed: " + config + " animation=" + itemAnimationSeen + " captured="
                                    + itemCaptured + " effect=" + itemEffectSeen + " count=" + itemCount(config));
                capture("item-" + itemActionIndex + "-effect");
                if (++itemActionIndex == ITEM_ACTIONS.length) {
                    finishImages();
                    passed = done = true;
                    System.out.println(
                            "PASS: unchanged Arsenal Use, three firework sizes, fireflies and confetti; native animations/effects and single inventory consumption");
                    app.shutdown();
                    return;
                }
                stage = 90;
                started = now;
            }
        }
    }
    /** Load one scene through the native command and drive free stock movement in it. */
    private void exploreTick(long now) throws Exception {
        if (app.Dp() == null) return;
        if (app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE) {
            if (!exploreWorldRequested
                    && !(app.Hf().mS() || app.GU())
                    && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())) {
                app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
                exploreWorldRequested = true;
            }
            return;
        }
        if (!Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())
                || app.Hf().mS()
                || app.GU()) return;
        var view = new View(app.GQ());
        if (view.PO() == null) return;
        if (exploreExit && exploreExitDestination != 0 && view.sceneId() == exploreExitDestination) {
            flags(view, 0);
            capture("explore-" + exploreScene + "-exit-arrival");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " walked from the arrival point into exit portal "
                    + exploreExitTrigger.id() + " and the stock client entered scene " + view.sceneId());
            app.shutdown();
            return;
        }
        if (view.sceneId() != exploreScene) {
            if (!exploreTravelRequested) {
                GLFW.glfwFocusWindow(app.getWindow());
                app.Hf().bn(exploreScene);
                exploreTravelRequested = true;
                exploreTravelAt = now;
                System.out.println("CHECK: native scene travel to " + exploreScene);
            } else if (now - exploreTravelAt > 30_000_000_000L) {
                throw new AssertionError("Scene " + exploreScene + " did not load; current scene=" + view.sceneId());
            }
            return;
        }
        if (stage == 0) {
            var own = authoritative.get(app.Dp().pawnId);
            if (own == null) return;
            GLFW.glfwFocusWindow(app.getWindow());
            exploreFromX = own.tQ().x;
            exploreFromY = own.tQ().y;
            capture("explore-" + exploreScene + "-arrival");
            stage = 1;
            exploreDirection = 0;
            exploreStepAt = now;
            System.out.println("CHECK: scene " + exploreScene + " loaded at " + own.tQ());
            return;
        }
        if (stage != 1) return;
        // Opt-in transport trace: rendered versus last authoritative record every 250 ms.
        var traceOwn = exploreTrace ? authoritative.get(app.Dp().pawnId) : null;
        if (traceOwn != null && view.PO() != null && now - exploreDriftAt > 250_000_000L) {
            var traceRendered = view.PO().acU();
            System.out.printf(
                    java.util.Locale.ROOT,
                    "DRIFT: d=%.3f rendered=(%.3f,%.3f) authority=(%.3f,%.3f) at=%d%n",
                    Math.hypot(traceRendered.tQ().x - traceOwn.tQ().x, traceRendered.tQ().y - traceOwn.tQ().y),
                    traceRendered.tQ().x,
                    traceRendered.tQ().y,
                    traceOwn.tQ().x,
                    traceOwn.tQ().y,
                    now / 1_000_000L);
            exploreDriftAt = now;
        }
        // The exit walk drives the knight far further than this probe; a cramped interior
        // would otherwise fail the free-movement gate before the route starts.
        if (!exploreExit && exploreDirection < 4) {
            if (now - exploreStepAt > 1_200_000_000L) {
                flags(view, 0);
                capture("explore-" + exploreScene + "-step-" + exploreDirection);
                exploreDirection++;
                exploreStepAt = now;
                return;
            }
            switch (exploreDirection) {
                case 0 -> moveToward(view, 0, 1, true);
                case 1 -> moveToward(view, 1, 0, true);
                case 2 -> moveToward(view, 0, -1, true);
                default -> moveToward(view, -1, 0, true);
            }
            return;
        }
        flags(view, 0);
        if (now - exploreStepAt < 500_000_000L) return;
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null) return;
        double moved = Math.hypot(own.tQ().x - exploreFromX, own.tQ().y - exploreFromY);
        // The free-movement gate runs once: a later route can deliberately lead back past
        // this origin, and measuring it again would call that returning walk a stuck pawn.
        if (!exploreExit && !exploreMovementChecked) {
            if (moved < 0.5)
                throw new AssertionError(
                        "Stock movement did not move the knight in scene " + exploreScene + " (" + moved + ")");
            exploreMovementChecked = true;
        }
        if (exploreExit) {
            exploreExitTick(view, own, now);
            return;
        }
        if (exploreInteract) {
            // The prompt is the server's; this proves the native entry reaches the stock client.
            exploreInteractionTick(view, own, now);
            return;
        }
        if (exploreBreak) {
            exploreBreakTick(view, own, now);
            return;
        }
        if (exploreRocket) {
            exploreRocketTick(view, own, now);
            return;
        }
        if (exploreShell) {
            exploreShellTick(view, own, now);
            return;
        }
        var rendered = view.PO().acU();
        double drift = Math.hypot(rendered.tQ().x - own.tQ().x, rendered.tQ().y - own.tQ().y);
        if (drift > .25) throw new AssertionError("Scene " + exploreScene + " prediction drift " + drift);
        capture("explore-" + exploreScene + "-moved");
        finishImages();
        passed = done = true;
        System.out.println("PASS: native scene " + exploreScene + " loaded and the controlled knight moved freely ("
                + String.format(java.util.Locale.ROOT, "%.2f", moved) + " units, drift "
                + String.format(java.util.Locale.ROOT, "%.2f", drift) + ")");
        app.shutdown();
    }
    /**
     * Walk to the scene's imported native prop interaction, wait for the stock prompt and press
     * interact. The prompt arrives on the knight's own actor state, so seeing it here is the
     * server's interaction target reaching the unchanged client; the dialog that follows proves
     * the authored graph ran.
     */
    private void exploreInteractionTick(View view, com.threerings.tudey.data.actor.Actor own, long now)
            throws Exception {
        if (exploreInteractionEntry == null) {
            var map = SceneCatalog.load(Path.of("content/maps")).scene(exploreScene);
            var entry = map.content().entries().stream()
                    .filter(e -> e.spec().text("kind", "").equals("SceneInteraction"))
                    .findFirst()
                    .orElseThrow(
                            () -> new AssertionError("scene " + exploreScene + " exports no native prop interaction"));
            exploreInteractionEntry = entry;
            exploreInteractionRoute = routeToInteraction(map, own.tQ().x, own.tQ().y, entry);
            exploreInteractionStep = 0;
            exploreInteractionBest = Float.MAX_VALUE;
            double length = 0;
            float lastX = own.tQ().x, lastY = own.tQ().y;
            for (var waypoint : exploreInteractionRoute) {
                length += Math.hypot(waypoint[0] - lastX, waypoint[1] - lastY);
                lastX = waypoint[0];
                lastY = waypoint[1];
            }
            System.out.println("CHECK: native prop interaction entry " + entry.key() + " at " + entry.x() + ","
                    + entry.y() + " (" + entry.spec().text("interaction-action", "") + "), route "
                    + exploreInteractionRoute.size() + " waypoints over "
                    + String.format(java.util.Locale.ROOT, "%.1f", length) + " units");
            return;
        }
        var entry = exploreInteractionEntry;
        if (exploreInteractionStep < exploreInteractionRoute.size()) {
            var point = exploreInteractionRoute.get(exploreInteractionStep);
            float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
            double distance = Math.hypot(dx, dy);
            if (distance < .30) {
                exploreInteractionStep++;
                moveToward(view, 0, 0, false);
            } else moveToward(view, dx, dy, true);
            // A blocked or dead walk used to surface only as the probe's own watchdog, which
            // named neither the position nor the waypoint it never reached.
            if (distance < exploreInteractionBest - .15) {
                exploreInteractionBest = (float) distance;
                exploreInteractionStallAt = now;
            } else if (now - exploreInteractionStallAt > 15_000_000_000L)
                throw new AssertionError("interaction walk stalled at " + own.tQ() + " on waypoint "
                        + exploreInteractionStep + "/" + exploreInteractionRoute.size() + " toward " + point[0] + ","
                        + point[1] + " (distance " + distance + ")");
            if (now - exploreInteractionLogAt > 5_000_000_000L) {
                exploreInteractionLogAt = now;
                System.out.println("NAV: interaction waypoint=" + exploreInteractionStep + "/"
                        + exploreInteractionRoute.size() + " at=" + own.tQ());
            }
            return;
        }
        if (!exploreInteractionPressed) {
            Object prompt = field(own, "_actionEntity").get(own);
            if (prompt instanceof com.threerings.tudey.data.EntityKey.Entry key
                    && String.valueOf(key.getKey()).equals(entry.key())) {
                moveToward(view, 0, 0, false);
                capture("explore-" + exploreScene + "-interaction-prompt");
                flags(view, InputBits.ACTION);
                exploreInteractionPressed = true;
                exploreInteractionPressedAt = now;
                System.out.println("CHECK: stock client shows the native interaction prompt for entry " + entry.key());
                return;
            }
            if (exploreInteractionStep > 4_000)
                throw new AssertionError("prop interaction prompt never appeared for entry " + entry.key());
            float dx = entry.x() - own.tQ().x, dy = entry.y() - own.tQ().y;
            exploreInteractionStep++;
            if (Math.hypot(dx, dy) > .82) moveToward(view, dx, dy, true);
            else moveToward(view, dx, dy, false);
            return;
        }
        flags(view, 0);
        var dialog = app.Dp().sceneDialog;
        String station = entry.spec().text("town-kind", "");
        if (!station.isEmpty()) {
            String expected = GfTestPlan.expectedDialog(station);
            String raw = entry.spec().text("station-recipes", "");
            List<String> wanted = raw.isEmpty() ? List.of() : List.of(raw.split(","));
            if (expected == null || !Class.forName(expected).isInstance(dialog)) {
                if (now - exploreInteractionPressedAt > 10_000_000_000L)
                    throw new AssertionError("station entry " + entry.key() + " opened "
                            + (dialog == null ? "no dialog" : dialog.getClass().getName()) + ", expected " + expected);
                return;
            }
            // The client receives the catalogue in our wire order and indexes it, so the
            // imported order itself is what this run proves.
            if (dialog instanceof com.threerings.projectx.craft.data.CrafterDialogInfo crafter) {
                var actual = new ArrayList<String>();
                if (crafter.recipes != null)
                    for (var recipe : crafter.recipes)
                        actual.add(recipe.ref == null ? "" : String.valueOf(recipe.ref.getName()));
                if (!wanted.equals(actual))
                    throw new AssertionError(
                            "station entry " + entry.key() + " served recipes " + actual + ", expected " + wanted);
            }
            capture("explore-" + exploreScene + "-interaction-dialog");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " prop station entry " + entry.key()
                    + " prompted the stock client and opened " + expected + " with " + wanted.size()
                    + " recipes in native order");
            app.shutdown();
            return;
        }
        if (dialog instanceof com.threerings.projectx.data.ConversationDialogInfo info) {
            String expected = System.getenv("TORTODRONE_GFX_INTERACTION_MESSAGE");
            if (expected != null && !expected.equals(info.message))
                throw new AssertionError("interaction opened " + info.message + ", expected " + expected);
            capture("explore-" + exploreScene + "-interaction-dialog");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " prop interaction entry " + entry.key()
                    + " prompted the stock client and opened conversation " + info.message);
            app.shutdown();
            return;
        }
        if (now - exploreInteractionPressedAt > 10_000_000_000L)
            throw new AssertionError("interaction on entry " + entry.key() + " opened no native conversation");
    }

    /**
     * Walk to the scene's nearest breakable block and swing. The block is the server's; a hit that
     * destroys it must take the same block out of the stock client's world.
     */
    private void exploreBreakTick(View view, com.threerings.tudey.data.actor.Actor own, long now) throws Exception {
        if (exploreBreakTarget == 0) {
            var target = authoritative.values().stream()
                    .filter(a -> a.PF() != null && a.PF().getName().startsWith("Block/Breakable/"))
                    .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                    .orElseThrow(() -> new AssertionError("scene " + exploreScene + " places no breakable block"));
            exploreBreakTarget = target.vP();
            exploreBreakName = target.PF().getName();
            var map = SceneCatalog.load(Path.of("content/maps")).scene(exploreScene);
            exploreBreakRoute = routeTo(map, own.tQ().x, own.tQ().y, target.tQ().x, target.tQ().y);
            exploreBreakAt = now;
            capture("explore-" + exploreScene + "-break-before");
            System.out.println("CHECK: breakable " + exploreBreakName + " at " + target.tQ() + ", route "
                    + exploreBreakRoute.size() + " waypoints");
            return;
        }
        var target = authoritative.get(exploreBreakTarget);
        if (target == null) {
            capture("explore-" + exploreScene + "-break-after");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " breakable " + exploreBreakName
                    + " left the stock client's world on the knight's own hit");
            app.shutdown();
            return;
        }
        // A block on a bush floor that never breaks is the failure report 24 describes.
        if (now - exploreBreakAt > 90_000_000_000L)
            throw new AssertionError("breakable " + exploreBreakName + " at " + target.tQ() + " survived; knight at "
                    + own.tQ() + " distance " + Math.hypot(target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y));
        double distance = Math.hypot(target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y);
        if (distance > 1.4 && exploreBreakStep < exploreBreakRoute.size()) {
            var point = exploreBreakRoute.get(exploreBreakStep);
            float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
            if (Math.hypot(dx, dy) < .30) exploreBreakStep++;
            else moveToward(view, dx, dy, true);
            return;
        }
        // Face the block and swing: the stock controller owns the attack, the server owns the hit.
        float dx = target.tQ().x - own.tQ().x, dy = target.tQ().y - own.tQ().y;
        moveToward(view, dx, dy, false);
        boolean swing = (now - exploreBreakAt) % 1_200_000_000L < 220_000_000L;
        flags(view, swing ? InputBits.ACTION : 0);
    }

    /**
     * Thrown Bomb Shell (#5): the floor's own respawn pad drops the shell, the stock attack button
     * throws it, and the landing has to run the authored land action well enough to spawn its
     * {@code (Bullet)} part. A shell that behaves like a statue never produces that part.
     */
    private void exploreShellTick(View view, com.threerings.tudey.data.actor.Actor own, long now) throws Exception {
        if (!exploreShellStarted) {
            exploreShellStarted = true;
            exploreShellAt = now;
            capture("explore-" + exploreScene + "-shell-before");
        }
        var bullet = authoritative.values().stream()
                .filter(a -> a.PF() != null && SHELL_BULLET.equals(a.PF().getName()))
                .findFirst();
        if (bullet.isPresent()) {
            var part = bullet.get();
            capture("explore-" + exploreScene + "-shell-bullet");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " threw " + SHELL + " and its authored"
                    + " landing spawned " + SHELL_BULLET + " at " + part.tQ() + " (knight at " + own.tQ() + ")");
            app.shutdown();
            return;
        }
        var shell = authoritative.values().stream()
                .filter(a -> a.PF() != null && SHELL.equals(a.PF().getName()))
                .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)));
        if (shell.isPresent()) {
            var target = shell.get();
            float dx = target.tQ().x - own.tQ().x, dy = target.tQ().y - own.tQ().y;
            if (Math.hypot(dx, dy) > 1.2) moveToward(view, dx, dy, true);
            else {
                moveToward(view, dx, dy, false);
                flags(view, (now - exploreShellAt) % 1_000_000_000L < 200_000_000L ? InputBits.ACTION : 0);
            }
            return;
        }
        moveToward(view, 0, 0, false);
        if (now - exploreShellAt > 40_000_000_000L)
            throw new AssertionError("no Bomb Shell was placed or thrown in scene " + exploreScene + "; knight at "
                    + own.tQ() + " shells="
                    + authoritative.values().stream()
                            .filter(a -> a.PF() != null && a.PF().getName().contains("Lift Objects"))
                            .map(a -> a.PF().getName() + "@" + a.tQ())
                            .toList());
    }

    /**
     * Stand beside an Ironclaw rocket block and wait for the block's own authored cycle to raise it:
     * the trap's native UP action launches a rocket {@code Bullet}, and that actor has to reach the
     * stock client's world without the probe inventing anything.
     */
    private void exploreRocketTick(View view, com.threerings.tudey.data.actor.Actor own, long now) throws Exception {
        if (exploreRocketBlock == 0) {
            var block = authoritative.values().stream()
                    .filter(a -> a.PF() != null && ROCKET_BLOCK.equals(a.PF().getName()))
                    .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                    .orElseThrow(() -> new AssertionError("scene " + exploreScene + " places no rocket block"));
            exploreRocketBlock = block.vP();
            exploreRocketAt = now;
            System.out.println("CHECK: nearest rocket block " + exploreRocketBlock + " at " + block.tQ() + ", "
                    + Math.hypot(block.tQ().x - own.tQ().x, block.tQ().y - own.tQ().y) + " units from the knight at "
                    + own.tQ());
            return;
        }
        // The block's own authored cycle raises it and the trap's native UP action fires the rocket;
        // the floor is 61 blocks wide, so this waits for the delivery instead of walking a door maze.
        var shot = authoritative.values().stream()
                .filter(a -> a.PF() != null && ROCKET_SHOT.equals(a.PF().getName()))
                .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)));
        if (shot.isPresent()) {
            var rocket = shot.get();
            double distance = Math.hypot(rocket.tQ().x - own.tQ().x, rocket.tQ().y - own.tQ().y);
            capture("explore-" + exploreScene + "-rocket");
            finishImages();
            passed = done = true;
            System.out.println("PASS: native scene " + exploreScene + " rocket block " + exploreRocketBlock
                    + " raised itself and launched " + ROCKET_SHOT
                    + " into the stock client's subscribed world at " + rocket.tQ() + ", " + distance
                    + " units from the knight at " + own.tQ());
            app.shutdown();
            return;
        }
        moveToward(view, 0, 0, false);
        if (now - exploreRocketAt > 45_000_000_000L) {
            var states = authoritative.values().stream()
                    .filter(a -> a.PF() != null && ROCKET_BLOCK.equals(a.PF().getName()))
                    .map(a -> a.vP() + "@" + a.tQ() + "="
                            + a.bT(com.threerings.projectx.dungeon.data.actor.Block.VANISHED))
                    .toList();
            throw new AssertionError("no rocket reached the client; knight at " + own.tQ() + " blocks " + states);
        }
    }

    /** Start the imported Shadow Beast mission through the native service and read the lobby bar. */
    private void missionTick(long now) throws Exception {
        if (app.Dp() == null || app.GQ() == null) return;
        if (app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE) {
            if (!missionWorldRequested
                    && !(app.Hf().mS() || app.GU())
                    && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())) {
                app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
                missionWorldRequested = true;
            }
            return;
        }
        if (!Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())
                || app.Hf().mS()
                || app.GU()) return;
        var view = new View(app.GQ());
        if (view.PO() == null) return;
        if (!missionStarted) {
            if (view.sceneId() != 1) return; // Wait for the entered Haven town.
            GLFW.glfwFocusWindow(app.getWindow());
            missionConfirm = new Confirm();
            ((com.threerings.projectx.mission.client.r) app.Hb().bY(com.threerings.projectx.mission.client.r.class))
                    .a(
                            "shadow_beast",
                            com.threerings.projectx.dungeon.data.DungeonCodes.Difficulty.MEDIUM,
                            true,
                            false,
                            false,
                            missionConfirm);
            missionStarted = true;
            missionStartedAt = now;
            System.out.println("CHECK: native mission start for shadow_beast from Haven");
            return;
        }
        if (!missionConfirm.done) return;
        if (missionConfirm.reason != null) {
            // The lobby dispatch can race the enteredPlace callback; retry that one refusal.
            if ("m.internal_error".equals(missionConfirm.reason) && now - missionStartedAt < 12_000_000_000L) {
                missionStarted = false;
                return;
            }
            throw new AssertionError("Native mission start refused: " + missionConfirm.reason);
        }
        if (view.sceneId() != 351) {
            if (now - missionStartedAt > 30_000_000_000L)
                throw new AssertionError("Shadow Beast lobby did not load; current scene=" + view.sceneId());
            return;
        }
        var party = app.Hq().Ds();
        if (!(party instanceof com.threerings.projectx.dungeon.data.MissionPartyObject mission))
            throw new AssertionError("Mission scene did not serve MissionPartyObject: "
                    + (party == null ? "null" : party.getClass().getName()));
        if (!"shadow_beast".equals(mission.missionId))
            throw new AssertionError("Mission party id mismatch: " + mission.missionId);
        if (mission.actualGateId <= 0 || mission.actualFloor != 0)
            throw new AssertionError(
                    "Mission gate/floor not published: gate=" + mission.actualGateId + " floor=" + mission.actualFloor);
        if (mission.visited == null || mission.visited.isEmpty())
            throw new AssertionError("Mission party publishes no room progress");
        String bar = null;
        for (var objective : app.Dp().objectives)
            if (objective.config != null && "%mission:o.shadow_beast".equals(objective.config.getText()))
                bar = objective.config.getText();
        if (bar == null) throw new AssertionError("PlayerObject.objectives does not carry %mission:o.shadow_beast");
        capture("mission-lobby-bar");
        finishImages();
        passed = done = true;
        System.out.println("PASS: native shadow_beast start -> authored lobby 351, MissionPartyObject gate="
                + mission.actualGateId + ", objective bar " + bar);
        app.shutdown();
    }

    private boolean tutorialEntryOnly;

    private void tutorialEntryTick(long now) throws Exception {
        if (app.Dp() == null || app.GQ() == null) return;
        if (started == 0) started = now;
        if (stage < 3 && now - started > 60_000_000_000L)
            throw new AssertionError("Tutorial entry timed out; zone=" + app.Dp().zoneId + " loading="
                    + (app.Hf().mS() || app.GU()));
        if (stage == 0
                && app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE
                && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())
                && !(app.Hf().mS() || app.GU())) {
            // The rebuilt ready-room view is client ec (extends dK and is built by the eb
            // controller that tracks the knight appearance); its "town" action is aU.Fj().
            app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
            stage = 1;
            return;
        }
        if ((app.Hf().mS() || app.GU())
                || !Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())) return;
        var view = new View(app.GQ());
        if (stage <= 1 && view.sceneId() == 1 && view.PO() != null) {
            GLFW.glfwFocusWindow(app.getWindow());
            app.Hf().bn(398);
            stage = 2;
            started = now;
            System.out.println("CHECK: native scene travel to original Crash Site 398");
            return;
        }
        if ((stage == 2 || freshOpening && stage == 0)
                && view.sceneId() == 398
                && view.PO() != null
                && view.PO().acU() instanceof Dungeoneer) {
            stage = 3;
            started = now;
        }
        if (tutorialOnly && stage >= 3) {
            tutorialPlayTick(view, now);
            return;
        }
        if (stage == 3 && now - started > 5_000_000_000L) {
            capture("crash-site-entrance");
            finishImages();
            passed = done = true;
            System.out.println(
                    "PASS: stock graphical Crash Site entry and controlled Dungeoneer remain connected for five seconds");
            app.shutdown();
        }
    }

    private boolean tutorialOnly;
    private org.tortodrone.core.world.MapScene tutorialMap;
    private int tutorialWaypoint, tutorialNode, tutorialBoss;
    private List<org.tortodrone.world.ScenePathing.Point> tutorialPath = List.of();
    private long tutorialResponseAt,
            tutorialProgressAt,
            tutorialCombatAt,
            tutorialRepathAt,
            tutorialRouteRetryAt,
            tutorialEnemySince;
    private float tutorialTolerance = .35f;
    private double tutorialBestDistance = Double.POSITIVE_INFINITY;
    private final Map<String, org.tortodrone.core.world.SceneContent.Spec> tutorialSpecs = new HashMap<>();
    private String tutorialDialog = "";
    private int tutorialEnemy;
    private float tutorialEnemyGoalX, tutorialEnemyGoalY;
    private float tutorialEnemyPoseX, tutorialEnemyPoseY;
    private float tutorialCollectedHeat;
    private long tutorialDeathAt;
    private final Set<String> tutorialEnemyAttacks = new HashSet<>();
    private final Set<String> tutorialHelperAttacks = new HashSet<>(), tutorialHelperDamage = new HashSet<>();
    private final Set<Integer> tutorialGiantHeads = new HashSet<>();
    private boolean tutorialGiantDamage;
    // The Giant encounter ends when the Giant is removed, not after a fixed delay: unreachable
    // support turrets are skipped and the fight only fails if the Giant stops losing health.
    private final Set<Integer> tutorialUnreachable = new HashSet<>();
    private boolean tutorialNoRoute;
    private float tutorialGiantHealth = Float.NaN;
    private long tutorialGiantProgressAt;
    private int tutorialPartyHealth = -1;
    private final Map<Integer, Float> tutorialMonsterHealth = new HashMap<>();
    private float tutorialLastX, tutorialLastY;
    private long tutorialStageAt, tutorialEndDialogAt, tutorialAmbushAt, tutorialRouteFailAt;
    private boolean tutorialExitStarted;
    private static final float[][] TUTORIAL_WALK = {
        {-21, -60},
        {-1.5f, -69},
        {-9.5f, -49},
        {-13, -29},
        {-26, -21},
        {-22.5f, -12},
        {-7.5f, -10},
        {-4.5f, -4},
        {-3.5f, 7.5f},
        {-3.5f, 16.5f},
        {8.5f, 39.5f},
        {7.5f, 50.5f},
        {11.5f, 57.5f}
    };

    private void tutorialPlayTick(View view, long now) throws Exception {
        if (view.sceneId() == 1) {
            if (stage != 6) {
                stage = 6;
                started = now;
                capture("haven-arrival");
            }
            if (now - started > 5_000_000_000L) {
                if (!tutorialEnemyAttacks.containsAll(Set.of(
                        "Character/NPC/Monster/Slime/Jelly Cube (Intro)",
                        "Character/NPC/Monster/Beast/Chromalisk/Chromalisk Whelp (Intro)",
                        "Character/NPC/Monster/Construct/Gun Puppy/Gun Puppy (TG)")))
                    throw new AssertionError(
                            "Tutorial did not exercise all three sourced enemy families: " + tutorialEnemyAttacks);
                boolean heated = false;
                for (var item : app.Dp().items)
                    if (item instanceof com.threerings.projectx.item.data.LevelItem
                            && field(item, "_heatProgress").getFloat(item) > 0) heated = true;
                if (tutorialCollectedHeat <= 0 || !heated)
                    throw new AssertionError("Collected floor heat did not reach native equipment progress at Haven");
                if (!tutorialHelperAttacks.containsAll(Set.of("Bygs", "Warden", "Wend"))
                        || tutorialHelperDamage.isEmpty())
                    throw new AssertionError("Original helper combat missing: attacks=" + tutorialHelperAttacks
                            + " Giant damage=" + tutorialHelperDamage);
                if (!tutorialGiantHeads.containsAll(Set.of(0, 1)) || !tutorialGiantDamage)
                    throw new AssertionError("Giant retaliation missing: native heads=" + tutorialGiantHeads
                            + " damage=" + tutorialGiantDamage);
                capture("haven-settled");
                finishImages();
                passed = done = true;
                System.out.println(
                        freshOpening
                                ? "PASS: native fresh-account knight creation -> automatic private Crash Site -> real movement/conversations/combat/helpers/Giant -> original doors/portal -> Haven and native heat settlement; reconnect checked by parent scenario"
                                : "PASS: stock graphical GM preview -> native combat/helpers/calibrated Giant -> original doors/portal -> Haven and heat; fresh creation/reconnect are separate scenarios");
                app.shutdown();
            }
            return;
        }
        if (view.sceneId() != 398) return;
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null) return;
        if (app.Hq().Ds() instanceof com.threerings.projectx.dungeon.data.LevelPartyObject party) {
            var heat = party.heat.f(app.Dp().yd());
            if (heat != null && heat.amount > tutorialCollectedHeat) {
                if (tutorialCollectedHeat == 0) capture("tutorial-heat-collected");
                tutorialCollectedHeat = heat.amount;
                System.out.println("HEAT: native floor amount=" + heat.amount);
            }
            var health = party.health.f(app.Dp().yd());
            if (health != null) {
                if (health.current <= 0) {
                    flags(view, 0);
                    if (tutorialDeathAt == 0) {
                        tutorialDeathAt = now;
                        capture("tutorial-pawn-dead");
                        System.out.println("DEATH: tutorial knight down; the native in-place respawn must restore it");
                    }
                    if (now - tutorialDeathAt > 8_000_000_000L)
                        throw new AssertionError(
                                "Tutorial pawn stayed dead past the native four-second in-place respawn");
                    return;
                }
                if (tutorialDeathAt != 0) {
                    tutorialDeathAt = 0;
                    capture("tutorial-pawn-respawned");
                    System.out.println(
                            "DEATH: native tutorial respawn restored the knight at " + health.current + " HP");
                }
            }
            // The stock client no longer streams discrete DamageEvents from the party
            // object; the same combat observations are derived from the authoritative
            // actor and member health deltas (see observeTutorialDamage).
            observeTutorialDamage(health == null ? -1 : health.current);
        }
        if (app.Dp().sceneDialog instanceof com.threerings.projectx.data.ConversationDialogInfo info) {
            flags(view, 0);
            String key = info.name + ":" + info.message;
            if (!key.equals(tutorialDialog) && now >= tutorialResponseAt) {
                tutorialDialog = key;
                tutorialResponseAt = now + 750_000_000L;
                capture("tutorial-dialog-" + tutorialWaypoint + "-" + Math.abs(key.hashCode()));
                System.out.println("DIALOG: " + key);
                if (info.message.equals("m.tut_warden_1a") && tutorialAmbushAt == 0) tutorialAmbushAt = now;
                if (info.message.equals("m.tut_warden_3a")) {
                    tutorialEndDialogAt = now;
                    System.out.println(
                            "CHECK: post-Giant Warden conversation; the authored door end opens five seconds later");
                }
                info.conversationService.f(0, new Confirm());
            }
            return;
        }
        if (tutorialProgressAt == 0) {
            capture("crash-site-entrance");
            tutorialProgressAt = now;
            tutorialLastX = own.tQ().x;
            tutorialLastY = own.tQ().y;
        } else if (tutorialLastX != 0 || tutorialLastY != 0) {
            // A scripted conversation can move the knight to its speaker. Restart route
            // planning from wherever the server placed it instead of counting the jump as
            // a stall against the old route's progress clock.
            double jump = Math.hypot(own.tQ().x - tutorialLastX, own.tQ().y - tutorialLastY);
            if (jump > 2.5) {
                System.out.println("NAV: scripted move " + tutorialLastX + "," + tutorialLastY + " -> " + own.tQ());
                tutorialPath = List.of();
                tutorialNode = 0;
                tutorialProgressAt = now;
                tutorialBestDistance = Double.POSITIVE_INFINITY;
                tutorialRouteRetryAt = 0;
            }
        }
        tutorialLastX = own.tQ().x;
        tutorialLastY = own.tQ().y;
        for (var actor : authoritative.values()) {
            if (actor.PF().getName().equals("Character/NPC/Monster/Boss/Tutorial, Ironwood Giant/Ironwood Giant")) {
                tutorialBoss = actor.vP();
                if (actor instanceof com.threerings.projectx.dungeon.data.actor.Monster monster
                        && monster.amN() >= 4
                        && tutorialGiantHeads.add(monster.amN() - 4)) {
                    capture("tutorial-giant-head-" + (monster.amN() - 4));
                    System.out.println("GIANT ATTACK: native head=" + (monster.amN() - 4));
                }
            }
            if (actor instanceof com.threerings.projectx.dungeon.data.actor.Monster monster
                    && monster.amN() >= 4
                    && actor.bT(com.threerings.projectx.dungeon.data.actor.Monster.TARGETED)
                    && actor.PF()
                            .getName()
                            .startsWith("Character/Scripted/Missions/Tutorial/Crashsite/Mini Boss/Knights/")) {
                String role =
                        actor.PF().getName().substring(actor.PF().getName().lastIndexOf('/') + 1);
                if (tutorialHelperAttacks.add(role)) {
                    capture("tutorial-helper-" + role);
                    System.out.println("HELPER ATTACK: " + role + " activity=" + monster.amN());
                }
            }
        }
        if (stage == 3 || stage == 4) {
            // Fight nearby live enemies with the stock controller. Do not drive through
            // them or change health/actor state in order to keep the route moving.
            Actor nearest = null;
            double distance = own.tQ().y > 55 ? 14 : 4.2;
            for (var actor : authoritative.values())
                if (actor instanceof com.threerings.projectx.dungeon.data.actor.Monster monster
                        && actor.PF().getName().startsWith("Character/NPC/Monster/")
                        && !actor.PF().getName().contains("Ironwood Giant")
                        && monsterHealth(actor) > 0
                        && !tutorialUnreachable.contains(actor.vP())) {
                    if (monster.amN() >= 4
                            && tutorialEnemyAttacks.add(actor.PF().getName())) {
                        capture("tutorial-enemy-attack-" + tutorialEnemyAttacks.size());
                        System.out.println("ENEMY: native attack " + actor.PF().getName() + " activity=" + monster.amN()
                                + " at=" + actor.tQ());
                    }
                    double d = Math.hypot(actor.tQ().x - own.tQ().x, actor.tQ().y - own.tQ().y);
                    if (d < distance) {
                        distance = d;
                        nearest = actor;
                    }
                }
            var locked = authoritative.get(tutorialEnemy);
            if (locked != null && monsterHealth(locked) > 0 && !tutorialUnreachable.contains(locked.vP())) {
                double d = Math.hypot(locked.tQ().x - own.tQ().x, locked.tQ().y - own.tQ().y);
                if (d < (own.tQ().y > 55 ? 14 : 4.2)) {
                    nearest = locked;
                    distance = d;
                }
            }
            if (nearest != null) {
                if (tutorialEnemy != nearest.vP()
                        || Math.hypot(nearest.tQ().x - tutorialEnemyPoseX, nearest.tQ().y - tutorialEnemyPoseY) > .35) {
                    tutorialEnemy = nearest.vP();
                    tutorialEnemySince = now;
                    tutorialPath = List.of();
                    tutorialProgressAt = now;
                    tutorialBestDistance = Double.POSITIVE_INFINITY;
                    tutorialEnemyPoseX = nearest.tQ().x;
                    tutorialEnemyPoseY = nearest.tQ().y;
                    tutorialEnemyGoalX = nearest.tQ().x - (float) ((nearest.tQ().x - own.tQ().x) / distance) * 1.25f;
                    tutorialEnemyGoalY = nearest.tQ().y - (float) ((nearest.tQ().y - own.tQ().y) / distance) * 1.25f;
                    System.out.println("COMBAT: approaching " + nearest.PF().getName() + " id=" + tutorialEnemy);
                }
                // The training grounds face the sword-only knight against ranged Gun Puppy
                // turrets; Rhendon's own briefing teaches the shield. Hold DEFEND through
                // their fire windows — natively the shield locks turning — and swing in the
                // rearm gaps. Melee monsters keep the standing swing fight.
                boolean ranged = nearest.PF().getName().contains("Construct/Gun Puppy");
                boolean firing = ranged
                        && nearest instanceof com.threerings.projectx.dungeon.data.actor.Monster monster
                        && monster.amN() >= 4;
                boolean moving = distance > 1.4;
                if (moving && own.tQ().y > 55) {
                    tutorialWalk(view, own, tutorialEnemyGoalX, tutorialEnemyGoalY, now);
                    if (tutorialNoRoute && now - tutorialEnemySince > 5_000_000_000L) {
                        System.out.println("COMBAT: no route to " + nearest.PF().getName() + " id=" + tutorialEnemy
                                + "; skipping it while the encounter continues");
                        tutorialUnreachable.add(tutorialEnemy);
                        tutorialEnemy = 0;
                        tutorialPath = List.of();
                        tutorialProgressAt = now;
                        tutorialNoRoute = false;
                        flags(view, 0);
                        return;
                    }
                } else moveToward(view, nearest.tQ().x - own.tQ().x, nearest.tQ().y - own.tQ().y, moving);
                boolean swing = !firing && (now - tutorialEnemySince) % 1_250_000_000L < 100_000_000L;
                flags(
                        view,
                        (moving ? InputBits.MOVING : 0)
                                | (swing ? InputBits.ACTION : 0)
                                | (firing ? InputBits.DEFEND : 0));
                if (!moving) {
                    tutorialProgressAt = now;
                    tutorialBestDistance = Double.POSITIVE_INFINITY;
                }
                return;
            }
            if (tutorialEnemy != 0) {
                tutorialEnemy = 0;
                tutorialPath = List.of();
                tutorialCombatAt = now;
            }
        }
        if (stage == 3 && tutorialWaypoint < TUTORIAL_WALK.length) {
            var target = TUTORIAL_WALK[tutorialWaypoint];
            boolean last = tutorialWaypoint == TUTORIAL_WALK.length - 1;
            // The final waypoint is the ambush trigger field: once its conversation has
            // fired the authored encounter is running and standing on the exact center is
            // no longer required (helpers and knights crowd it during the fight).
            boolean reached = tutorialWalk(view, own, target[0], target[1], now) || last && tutorialAmbushAt != 0;
            if (reached) {
                System.out.println("WALK: " + tutorialWaypoint + " -> " + own.tQ());
                tutorialWaypoint++;
                tutorialPath = List.of();
                tutorialNode = 0;
                tutorialProgressAt = now;
                tutorialBestDistance = Double.POSITIVE_INFINITY;
            }
            return;
        }
        if (stage == 3) {
            var boss = authoritative.values().stream()
                    .filter(a -> a.PF().getName()
                            .equals("Character/NPC/Monster/Boss/Tutorial, Ironwood Giant/Ironwood Giant"))
                    .findFirst()
                    .orElse(null);
            if (boss == null) {
                if (tutorialBoss != 0 && !tutorialHelperDamage.isEmpty()) {
                    stage = 5;
                    tutorialStageAt = now;
                    tutorialWaypoint = 0;
                    tutorialPath = List.of();
                    tutorialNode = 0;
                    tutorialProgressAt = now;
                    capture("ironwood-giant-removed");
                    return;
                }
                // The encounter starts with the ambush conversation, so measure the spawn
                // budget from there rather than from scene entry (which includes the walk).
                long ambushRef = tutorialAmbushAt != 0 ? tutorialAmbushAt : started;
                if (now - ambushRef > 90_000_000_000L)
                    throw new AssertionError("Original conversation did not spawn Giant");
                return;
            }
            tutorialBoss = boss.vP();
            boolean near = Math.hypot(boss.tQ().x - own.tQ().x, boss.tQ().y - own.tQ().y) < 6;
            if (near || tutorialWalk(view, own, boss.tQ().x, boss.tQ().y - 1.75f, now)) {
                flags(view, 0);
                stage = 4;
                tutorialCombatAt = tutorialGiantProgressAt = now;
                tutorialGiantHealth = monsterHealth(boss);
                capture("ironwood-giant-encounter");
            }
            return;
        }
        if (stage == 4) {
            var boss = authoritative.get(tutorialBoss);
            if (boss == null) {
                stage = 5;
                tutorialStageAt = now;
                tutorialWaypoint = 0;
                tutorialPath = List.of();
                tutorialNode = 0;
                tutorialProgressAt = now;
                capture("ironwood-giant-removed");
                return;
            }
            moveToward(view, boss.tQ().x - own.tQ().x, boss.tQ().y - own.tQ().y, false);
            boolean guard = tutorialGiantDamage
                    && boss instanceof com.threerings.projectx.dungeon.data.actor.Monster monster
                    && (monster.amN() == 4 || monster.amN() == 5 && lastStamp - monster.amO() < 2800);
            flags(
                    view,
                    guard
                            ? InputBits.DEFEND
                            : (now - tutorialCombatAt) % 1_250_000_000L < 100_000_000L ? InputBits.ACTION : 0);
            float giantHealth = monsterHealth(boss);
            if (!(giantHealth >= tutorialGiantHealth)) {
                tutorialGiantHealth = giantHealth;
                tutorialGiantProgressAt = now;
            }
            if (now - tutorialGiantProgressAt > 120_000_000_000L)
                throw new AssertionError("Giant fight stalled for 120 s; health=" + giantHealth);
            return;
        }
        if (stage == 5) {
            // The authored post-Giant sequence owns the knight for ~10.7 s: its removal
            // handler destroys the supports, ends the knights, then runs the closing Warden
            // conversation and finally signals "open" on "door end" five seconds later.
            // Idle through all of that instead of racing the script into a closed gate.
            if (tutorialEndDialogAt == 0) {
                flags(view, 0);
                if (now - tutorialStageAt > 60_000_000_000L)
                    throw new AssertionError("Post-Giant Warden conversation never arrived");
                return;
            }
            if (!tutorialExitStarted) {
                if (now - tutorialEndDialogAt < 6_000_000_000L) {
                    flags(view, 0);
                    return;
                }
                // The authored "player_enter_base" field at (12.5, 90.5) grabs the knight
                // for the level-end sequence, so the corridor waypoint is reached at its
                // edge rather than at its centre.
                tutorialTolerance = .6f;
                tutorialExitStarted = true;
                tutorialWaypoint = 0;
                tutorialPath = List.of();
                tutorialNode = 0;
                tutorialProgressAt = now;
                tutorialBestDistance = Double.POSITIVE_INFINITY;
                tutorialRepathAt = 0;
                tutorialRouteRetryAt = 0;
                System.out.println("EXIT: authored Giant sequence settled; walking to the portal from " + own.tQ());
            }
            float[][] exit = {{13.5f, 70}, {13.5f, 90.5f}, {13, 96.5f}};
            if (tutorialWaypoint < exit.length) {
                if (tutorialWalk(view, own, exit[tutorialWaypoint][0], exit[tutorialWaypoint][1], now)) {
                    tutorialWaypoint++;
                    tutorialPath = List.of();
                    tutorialNode = 0;
                    tutorialProgressAt = now;
                    capture("tutorial-exit-walk-" + tutorialWaypoint);
                }
            } else {
                flags(view, 0);
                var root = app.getRoot();
                for (int i = 0; i < root.getWindowCount(); i++)
                    if (root.getWindow(i) instanceof com.threerings.projectx.dungeon.client.EndOfLevelWindow report)
                        report.cm(true);
            }
        }
    }

    private boolean tutorialWalk(View view, Actor own, float x, float y, long now) throws Exception {
        // Route planning provides input targets only. The stock controller and server
        // still decide movement, collision, attack eligibility and progression.
        if (Math.hypot(own.tQ().x - x, own.tQ().y - y) < tutorialTolerance) {
            flags(view, 0);
            return true;
        }
        if (tutorialPath.isEmpty()) {
            if (now < tutorialRouteRetryAt) {
                flags(view, 0);
                return false;
            }
            if (tutorialSpecs.isEmpty())
                for (var e : tutorialMap.content().entries()) {
                    tutorialSpecs.putIfAbsent(e.spec().config().name(), e.spec());
                    if (!e.spec().text("action", "").isEmpty())
                        tutorialSpawnSpecs(org.tortodrone.core.world.SceneActions.parse(
                                e.spec().text("action", "")));
                }
            int mask = Math.round(tutorialMap.content().stats().get("player.collision-mask"));
            // Snapshot solid obstacles once per plan. The traversal lambda runs tens of
            // thousands of times for a blocked destination, so resolving actor config text
            // and scanning every authoritative actor per sample made the probe itself stall
            // the client and hide the behaviour it is measuring.
            float ownX = own.tQ().x, ownY = own.tQ().y;
            var solids = new ArrayList<Object[]>();
            for (var obstacle : authoritative.values())
                if (obstacle.vP() != own.vP()) {
                    var spec = tutorialSpecs.get(obstacle.PF().getName());
                    if (spec == null
                            || (spec.integer("collision-flags", 0) & mask) == 0
                            || spec.text("damage-action", "").equals("destroy")
                            || Set.of("TimedBlock", "StoneBlock").contains(spec.text("kind", ""))
                            || spec.text("kind", "").equals("Door")
                                    && obstacle.bT(com.threerings.projectx.dungeon.data.actor.Door.OPEN)) continue;
                    float sx = obstacle.tQ().x, sy = obstacle.tQ().y, sh = obstacle.tR();
                    // A scripted reposition can leave the knight overlapping a door or a
                    // helper's footprint. Ignore anything already covering the pawn so
                    // the escape route is plannable; the server still owns collision.
                    if (spec.contains(sx, sy, sh, ownX, ownY, ScenePortals.PAWN_RADIUS)) continue;
                    solids.add(new Object[] {spec, sx, sy, sh});
                }
            tutorialPath = org.tortodrone.world.ScenePathing.route(ownX, ownY, x, y, (sx, sy, tx, ty) -> {
                // A half-unit step keeps consecutive samples closer than the pawn
                // footprint, so planning cannot tunnel through a thin obstacle while it
                // costs a fifth of the per-sample collision work.
                int count = Math.max(1, (int) Math.ceil(Math.hypot(tx - sx, ty - sy) / .5));
                for (int i = 1; i <= count; i++) {
                    float px = sx + (tx - sx) * i / count, py = sy + (ty - sy) * i / count;
                    if (!tutorialMap.staticCollision().floorSupported(px, py)
                            || tutorialMap
                                    .staticCollision()
                                    .penetration(mask, px, py, ScenePortals.PAWN_RADIUS)
                                    .present()) return false;
                    for (var solid : solids)
                        if (((SceneContent.Spec) solid[0])
                                .contains(
                                        (Float) solid[1],
                                        (Float) solid[2],
                                        (Float) solid[3],
                                        px,
                                        py,
                                        ScenePortals.PAWN_RADIUS)) return false;
                }
                return true;
            });
            tutorialNode = 0;
            tutorialNoRoute = tutorialPath.isEmpty();
            if (tutorialPath.isEmpty()) {
                flags(view, 0);
                tutorialRouteRetryAt = now + 500_000_000L;
                // Measure an unreachable destination from this attempt, not from the last
                // improvement: combat resets the progress clock while the knight fights.
                if (tutorialRouteFailAt == 0) tutorialRouteFailAt = now;
                if (!giantAlive() && now - tutorialRouteFailAt > 20_000_000_000L)
                    throw new AssertionError("No collision route from " + own.tQ() + " to " + x + "," + y);
                tutorialProgressAt = now;
                return false;
            }
            tutorialRouteFailAt = 0;
        }
        while (tutorialNode < tutorialPath.size()
                && Math.hypot(
                                own.tQ().x - tutorialPath.get(tutorialNode).x(),
                                own.tQ().y - tutorialPath.get(tutorialNode).y())
                        < .2) tutorialNode++;
        if (tutorialNode == tutorialPath.size()) {
            tutorialPath = List.of();
            return false;
        }
        var point = tutorialPath.get(tutorialNode);
        moveToward(view, point.x() - own.tQ().x, point.y() - own.tQ().y, true);
        double distance = Math.hypot(own.tQ().x - x, own.tQ().y - y);
        if (distance < tutorialBestDistance - .12) {
            tutorialBestDistance = distance;
            tutorialProgressAt = now;
        }
        if (now - tutorialRepathAt > 5_000_000_000L) {
            tutorialRepathAt = now;
            System.out.println("NAV: waypoint=" + tutorialWaypoint + " at=" + own.tQ() + " node=" + point + " target="
                    + x + "," + y);
        }
        if (now - tutorialProgressAt > 2_000_000_000L && now - tutorialRepathAt > 1_000_000_000L) {
            tutorialPath = List.of();
        }
        if (now - tutorialProgressAt > 500_000_000L)
            flags(
                    view,
                    (now - tutorialProgressAt) % 1_250_000_000L < 150_000_000L ? InputBits.ACTION : InputBits.MOVING);
        if (!giantAlive() && now - tutorialProgressAt > 15_000_000_000L)
            throw new AssertionError("Normal tutorial input blocked at " + own.tQ() + " toward " + point + " waypoint="
                    + tutorialWaypoint);
        return false;
    }

    private boolean giantAlive() throws Exception {
        for (var a : authoritative.values())
            if (a.PF().getName().equals("Character/NPC/Monster/Boss/Tutorial, Ironwood Giant/Ironwood Giant")
                    && monsterHealth(a) > 0) return true;
        return false;
    }

    private void tutorialSpawnSpecs(org.tortodrone.core.world.SceneActions.Action action) {
        if (action == null) return;
        if (action instanceof org.tortodrone.core.world.SceneActions.Spawn spawn) {
            var spec = new org.tortodrone.core.world.SceneContent.Spec(spawn.fields());
            tutorialSpecs.putIfAbsent(spec.config().name(), spec);
        } else if (action instanceof org.tortodrone.core.world.SceneActions.Delay delay)
            tutorialSpawnSpecs(delay.action());
        else if (action instanceof org.tortodrone.core.world.SceneActions.Sequence sequence)
            sequence.actions().forEach(this::tutorialSpawnSpecs);
        else if (action instanceof org.tortodrone.core.world.SceneActions.Choice choice)
            choice.actions().forEach(this::tutorialSpawnSpecs);
        else if (action instanceof org.tortodrone.core.world.SceneActions.Limited limited) {
            tutorialSpawnSpecs(limited.action());
            tutorialSpawnSpecs(limited.otherwise());
        }
    }

    private void checkCampObjective() {
        if (app.Dp().objectives.size() != 1) throw new AssertionError("Expected one persistent Camp objective");
        var objective = app.Dp().objectives.iterator().next();
        if (objective.qb() != 0
                || objective.persistence != com.threerings.projectx.config.Persistence.KNIGHT
                || !(objective.config instanceof com.threerings.projectx.config.ObjectiveConfig.Simple simple)
                || !simple.text.equals("m.find_rhendon"))
            throw new AssertionError("Native Camp objective fields differ");
    }

    private void campStoryTick(View view, long now) throws Exception {
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null || view.sceneId() != 217) return;
        if (stage == 2) {
            GLFW.glfwFocusWindow(app.getWindow());
            capture("camp-initial");
            tutorialMap = org.tortodrone.resources.ContentManager.load(
                            Path.of(System.getProperty("appdir")).getParent())
                    .scenes()
                    .scene(217);
            tutorialPath = List.of();
            tutorialSpecs.clear();
            tutorialProgressAt = now;
            tutorialBestDistance = Double.POSITIVE_INFINITY;
            stage = 7;
        }
        var greta = authoritative.values().stream()
                .filter(a -> a.PF().getName().equals("Character/NPC/Rescue Camp/Greta 2"))
                .findFirst()
                .orElseThrow();
        if (stage == 7) {
            if (now - started < 2_000_000_000L) return;
            if (now - started > 4_000_000_000L && now - started < 4_100_000_000L) capture("camp-walk");
            if (!tutorialWalk(view, own, greta.tQ().x, greta.tQ().y - 1.15f, now)) return;
            moveToward(view, greta.tQ().x - own.tQ().x, greta.tQ().y - own.tQ().y, false);
            flags(view, 0);
            stage = 8;
            started = now;
            return;
        }
        if (stage == 8 && now - started > 500_000_000L) {
            flags(view, InputBits.ACTION);
            stage = 9;
            started = now;
            return;
        }
        if (stage == 9) {
            flags(view, 0);
            if (app.Dp().sceneDialog instanceof com.threerings.projectx.data.ConversationDialogInfo info) {
                if (campPanel < 3
                        && info.message.equals("m.rc_greet2_" + (campPanel + 1) + "a")
                        && now >= campResponseAt) {
                    capture("camp-greta-panel-" + (campPanel + 1));
                    System.out.println("DIALOG: " + info.name + ":" + info.message);
                    info.conversationService.f(0, new Confirm());
                    campPanel++;
                    campResponseAt = now + 1_000_000_000L;
                }
            } else if (campPanel == 3 && !app.Dp().objectives.isEmpty() && now >= campResponseAt) {
                checkCampObjective();
                capture("camp-find-rhendon-objective");
                if (campProgression) {
                    stage = 10;
                    campPanel = 0;
                    tutorialPath = List.of();
                    tutorialProgressAt = now;
                    tutorialBestDistance = Double.POSITIVE_INFINITY;
                    return;
                }
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: original Camp entry -> normal collision walk -> native Greta interaction -> all three localized panels/image -> KNIGHT findRhendon objective; completed-tutorial checkpoint fixture, reconnect checked separately");
                app.shutdown();
            }
            if (now - started > 15_000_000_000L)
                throw new AssertionError("Greta conversation/objective did not finish; panel=" + campPanel);
        }
        if (stage == 10) {
            var rhendon = authoritative.values().stream()
                    .filter(a -> a.PF().getName().equals("Character/NPC/Rescue Camp/Rhendon, Rescue Camp"))
                    .findFirst()
                    .orElseThrow();
            if (!tutorialWalk(view, own, rhendon.tQ().x, rhendon.tQ().y - 1.15f, now)) return;
            moveToward(view, rhendon.tQ().x - own.tQ().x, rhendon.tQ().y - own.tQ().y, false);
            flags(view, 0);
            stage = 11;
            started = now;
            return;
        }
        if (stage == 11 && now - started > 500_000_000L) {
            flags(view, InputBits.ACTION);
            stage = 12;
            started = now;
            return;
        }
        if (stage == 12) {
            flags(view, 0);
            if (app.Dp().sceneDialog instanceof com.threerings.projectx.data.ConversationDialogInfo info) {
                if (campPanel < 3
                        && info.message.equals("m.securing_camp_" + (campPanel + 1) + "a")
                        && now >= campResponseAt) {
                    capture("camp-rhendon-panel-" + (campPanel + 1));
                    System.out.println("DIALOG: " + info.name + ":" + info.message);
                    info.conversationService.f(0, new Confirm());
                    campPanel++;
                    campResponseAt = now + 1_500_000_000L;
                }
            } else if (campPanel == 3
                    && app.Dp().sceneDialog
                            instanceof com.threerings.projectx.mission.data.MissionCompleteDialogInfo info
                    && now >= campResponseAt) {
                checkCampMission();
                if (!info.missionId.equals("securing_camp")
                        || info.showing
                                != com.threerings.projectx.mission.data.MissionCompleteDialogInfo.Showing.IMMEDIATE
                        || !info.newRank
                        || info.prestige != 10
                        || info.rewards.size() != 20)
                    throw new AssertionError("Native mission completion dialog differs");
                capture("camp-securing-mission-complete");
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: native Camp walk/Greta objective -> Rhendon full briefing -> Securing Camp completion window, exact rewards, rank 1-2, prestige 10 and Missions button; checkpoint fixture, reconnect checked separately");
                app.shutdown();
            }
            if (now - started > 20_000_000_000L)
                throw new AssertionError("Rhendon briefing/mission did not complete; panel=" + campPanel + " dialog="
                        + app.Dp().sceneDialog);
        }
    }

    private void checkCampMission() {
        var player = app.Dp();
        var receipt = player.completedMissions.f("securing_camp");
        if (receipt == null
                || receipt.completed <= 0
                || receipt.difficulty != null
                || player.rank.rank != 1
                || player.rank.subrank != 2
                || player.prestige != 10
                || !player.objectives.isEmpty()
                || itemCount("Rarity/Fire Crystal/Cracked") != 15
                || itemCount("Rarity/Spark of Life") != 5)
            throw new AssertionError("Native Securing Camp state/rewards differ");
    }
    /** One isolated stock-client scenario: the Ready Room Uplink Mail tab must leave Loading. */
    private void readyRoomMailTick(long now) throws Exception {
        if (app.Dp() == null || app.GQ() == null) return;
        var hudType = Class.forName("com.threerings.projectx.client.au");
        var ctxType = Class.forName("com.threerings.projectx.util.x");
        if (stage == 0
                && app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE
                && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())
                && !(app.Hf().mS() || app.GU())) {
            if (started == 0) started = now;
            if (now - started < 3_000_000_000L) return;
            capture("ready-room");
            stage = 1;
            started = now;
        } else if (stage == 1) {
            // Fresh disposable preferences open the native Uplink window on their own; reuse
            // exactly that window and switch its tab strip the way a stock player would.
            var root = app.getRoot();
            Object window = null;
            if (root != null)
                for (int i = root.getWindowCount() - 1; i >= 0 && window == null; i--)
                    if (root.getWindow(i) instanceof com.threerings.projectx.client.UplinkWindow uplink)
                        window = uplink;
            if (window == null) {
                // Fallback: the native i-hotkey action itself opens the mail window.
                if (now - started > 3_000_000_000L) {
                    var hud = hudType.getMethod("i", ctxType).invoke(null, app);
                    if (hud != null) hud.getClass().getMethod("En").invoke(hud);
                }
                if (now - started > 20_000_000_000L) throw new AssertionError("Ready Room uplink window never opened");
                return;
            }
            mailWindow = window;
            stage = 2;
            started = now;
            System.out.println("CHECK: native Ready Room uplink window open");
        } else if (stage == 2) {
            // The stock open-mail action O(id): selects the MAIL tab and switches the panel to
            // its inbox pane, which is what actually issues the native mail headers request.
            mailWindow.getClass().getMethod("O", long.class).invoke(mailWindow, 0L);
            stage = 3;
            started = now;
            System.out.println("CHECK: native Ready Room uplink mail open");
        } else if (stage == 3) {
            // The stock list label is m.loading until the headers callback; the empty inbox
            // label only appears on native success, and the window must still be showing.
            if (!(Boolean) mailWindow.getClass().getMethod("isAdded").invoke(mailWindow))
                throw new AssertionError("Ready Room mail window was dismissed during the scenario");
            String inbox = readyRoomInbox(mailWindow);
            if (inbox != null) {
                if (mailCampaign) {
                    if (inbox.isEmpty()) {
                        // The stock list paints m.empty_inbox before the headers callback; give the
                        // native mail request time to replace it before declaring the mailbox empty.
                        if (now - started > 2_000_000_000L)
                            throw new AssertionError("Seeded campaign mailbox is empty");
                        return;
                    }
                    if (!inbox.startsWith("mail count 2"))
                        throw new AssertionError("Expected the seeded campaign and direct letters; got " + inbox);
                    capture("ready-room-mail-campaign");
                    finishImages();
                    passed = done = true;
                    System.out.println(
                            "PASS: stock graphical Ready Room Mail lists the seeded campaign and direct letters with custom senders");
                    app.shutdown();
                    return;
                }
                if (!inbox.isEmpty())
                    throw new AssertionError("Fresh seeded mailbox unexpectedly returned mail: " + inbox);
                capture("ready-room-mail");
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: stock graphical Ready Room Mail reaches the native empty inbox instead of staying on Loading");
                app.shutdown();
            }
            if (now - started > 20_000_000_000L)
                throw new AssertionError("Ready Room Mail stayed on Loading; resolved=" + readyRoomInbox(mailWindow));
        }
    }

    private Object mailWindow;
    /** Non-null only once the mailbox list label left m.loading: "" is the native empty inbox. */
    private String readyRoomInbox(Object window) throws Exception {
        if (window == null) return null;
        Object uplink = field(window, "aRb").get(window);
        if (uplink == null) return null;
        Object panel = field(uplink, "aQZ").get(uplink);
        if (panel == null) return null;
        var messages = field(panel, "_msgs").get(panel);
        var label = (com.threerings.opengl.gui.Label) field(panel, "cdL").get(panel);
        if (label == null) return null;
        Object empty = messages.getClass().getMethod("cT", String.class).invoke(messages, "m.empty_inbox");
        String text = label.getText();
        if (text == null
                || text.equals(messages.getClass().getMethod("cT", String.class).invoke(messages, "m.loading")))
            return null;
        int count = ((Map<?, ?>) field(panel, "cdM").get(panel)).size();
        return text.equals(empty) && count == 0 ? "" : "mail count " + count + " label " + text;
    }
    /** One isolated stock-client scenario: the Ready Room Forge window must forge the heated Proto Sword. */
    private void readyRoomForgeTick(long now) throws Exception {
        if (app.Dp() == null || app.GQ() == null) return;
        Object item = null;
        for (var held : app.Dp().items)
            if (held instanceof com.threerings.projectx.item.data.LevelItem
                    && "Weapon/Sword/Proto Sword".equals(held.c(app).getName())) item = held;
        if (stage == 0
                && app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE
                && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())
                && !(app.Hf().mS() || app.GU())) {
            if (started == 0) started = now;
            if (now - started < 3_000_000_000L) return;
            if (item == null)
                throw new AssertionError("The forge seed's Proto Sword is missing from the native arsenal");
            capture("ready-room");
            stage = 1;
            started = now;
        } else if (stage == 1) {
            // The stock Arsenal forge_item action: the HUD opens the native Forge window preselecting a LevelItem.
            var hudType = Class.forName("com.threerings.projectx.client.au");
            var ctxType = Class.forName("com.threerings.projectx.util.x");
            var hud = hudType.getMethod("i", ctxType).invoke(null, app);
            if (hud == null) throw new AssertionError("The Ready Room exposes no native Forge HUD");
            hudType.getMethod("a", Class.forName("com.threerings.projectx.item.data.LevelItem"))
                    .invoke(hud, item);
            stage = 2;
            started = now;
            System.out.println("CHECK: native Ready Room forge window opens on the heated Proto Sword");
        } else if (stage == 2) {
            Object window = null;
            var root = app.getRoot();
            if (root != null)
                for (int i = root.getWindowCount() - 1; i >= 0 && window == null; i--) {
                    var open = root.getWindow(i);
                    if (open != null && open.getClass().getName().equals("com.threerings.projectx.item.client.q"))
                        window = open;
                }
            if (window == null) {
                if (now - started > 20_000_000_000L) throw new AssertionError("Ready Room forge window never opened");
                return;
            }
            var panel = field(window, "bIQ").get(window);
            var button = field(panel, "bIB").get(panel);
            if (!(Boolean) button.getClass().getMethod("isEnabled").invoke(button)) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("The stock forge button stayed disabled in the Ready Room");
                return;
            }
            // aaO() is exactly what the stock btn_forge action runs: the native forge request.
            var forge = panel.getClass().getDeclaredMethod("aaO");
            forge.setAccessible(true);
            forge.invoke(panel);
            stage = 3;
            started = now;
            System.out.println("CHECK: native Ready Room forge request sent");
        } else if (stage == 3) {
            if (item == null) throw new AssertionError("The Proto Sword disappeared from the native arsenal");
            int level = item.getClass().getMethod("wH").invoke(item) instanceof Integer value ? value : -1;
            int crystals = itemCount("Rarity/Fire Crystal/Cracked");
            if (level == 1 && crystals == 4) {
                capture("ready-room-forge");
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: stock graphical Ready Room Forge window forges the heated Proto Sword and consumes its fire crystals");
                app.shutdown();
            }
            if (now - started > 20_000_000_000L)
                throw new AssertionError(
                        "Ready Room forge never completed; sword level=" + level + " crystals=" + crystals);
        }
    }

    private void readyRoomTick(long now) throws Exception {
        if (app.Dp() == null || app.GQ() == null) return;
        if (stage == 0
                && app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE
                && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())
                && !(app.Hf().mS() || app.GU())) {
            if (started == 0) started = now;
            if (now - started < 3_000_000_000L) return;
            capture("ready-room");
            // The rebuilt ready-room view (client ec, built by the eb controller) exposes
            // its "town" action as aU.Fj().
            app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
            stage = 1;
            started = now;
            System.out.println("CHECK: native Ready Room town action");
        } else if (stage == 1) {
            if (now - started > 20_000_000_000L)
                throw new AssertionError("Ready Room return did not load Haven; zone=" + app.Dp().zoneId + " loading="
                        + (app.Hf().mS() || app.GU()));
            if (!Class.forName("com.threerings.projectx.town.a.c").isInstance(app.GQ())) return;
            var model = (com.threerings.tudey.data.TudeySceneModel)
                    app.GQ().getClass().getMethod("YT").invoke(app.GQ());
            if (model != null
                    && model.sceneId == readyRoomDestination
                    && !(app.Hf().mS() || app.GU())
                    && new View(app.GQ()).PO() != null
                    && new View(app.GQ()).PO().acU().vP() == app.Dp().pawnId) {
                stage = 2;
                started = now;
            }
        } else if (stage == 2 && now - started > 3_000_000_000L) {
            String shot = "ready-room-return-" + readyRoomDestination;
            capture(shot);
            finishImages();
            if (!noCapture) {
                var image = ImageIO.read(output.resolve(shot + ".png").toFile());
                if (Arrays.stream(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()))
                                .distinct()
                                .limit(33)
                                .count()
                        < 33) throw new AssertionError("Haven framebuffer remained blank after the transition");
            }
            if (campStoryReturn) checkCampObjective();
            if (campProgressionReturn) checkCampMission();
            passed = done = true;
            System.out.println("PASS: stock graphical Ready Room returns to saved scene " + readyRoomDestination
                    + " and renders its controlled pawn");
            app.shutdown();
        }
    }

    private void tick() {
        if (done) return;
        try {
            long now = System.nanoTime();
            if (!windowPrepared) {
                windowPrepared = true;
                // An explicit TORTODRONE_GFX_WINDOW is applied by the launcher before the window
                // exists; pin it once so a tiling window manager cannot stretch it and the run
                // reports the capture size it asked for. The default leaves the stock client's
                // own window alone, exactly like the first graphical runs.
                long window = app.getWindow();
                if (window != 0L) {
                    if (windowPinSize) {
                        if (GLFW.glfwGetWindowMonitor(window) != 0L)
                            GLFW.glfwSetWindowMonitor(
                                    window, 0L, 0, 0, windowRequestWidth, windowRequestHeight, GLFW.GLFW_DONT_CARE);
                        GLFW.glfwSetWindowSizeLimits(
                                window,
                                windowRequestWidth,
                                windowRequestHeight,
                                windowRequestWidth,
                                windowRequestHeight);
                        GLFW.glfwSetWindowSize(window, windowRequestWidth, windowRequestHeight);
                        if (windowRequestX >= 0 && windowRequestY >= 0)
                            GLFW.glfwSetWindowPos(window, windowRequestX, windowRequestY);
                    }
                    GLFW.glfwFocusWindow(window);
                    var windowWidth = BufferUtils.createIntBuffer(1);
                    var windowHeight = BufferUtils.createIntBuffer(1);
                    GLFW.glfwGetWindowSize(window, windowWidth, windowHeight);
                    var windowX = BufferUtils.createIntBuffer(1);
                    var windowY = BufferUtils.createIntBuffer(1);
                    GLFW.glfwGetWindowPos(window, windowX, windowY);
                    System.out.println("WINDOW: windowed=" + (GLFW.glfwGetWindowMonitor(window) == 0L)
                            + " window=" + windowWidth.get(0) + "x" + windowHeight.get(0) + " pos="
                            + windowX.get(0) + "," + windowY.get(0) + " framebuffer="
                            + app.getWindowWidth() + "x" + app.getWindowHeight());
                }
            }
            // Opt-in client stall trace: a run-queue gap means the stock client stopped servicing ticks.
            if (exploreTrace && lastProbeTickAt != 0 && now - lastProbeTickAt > 300_000_000L)
                System.out.printf(
                        java.util.Locale.ROOT,
                        "STALL: client run-queue gap %.2fs stage=%d actors=%d at=%s%n",
                        (now - lastProbeTickAt) / 1e9,
                        stage,
                        authoritative.size(),
                        java.time.LocalTime.now().withNano(0));
            lastProbeTickAt = now;
            // Automated scenarios keep the stock client's default windowed display:
            // fullscreen is reserved for the owner's interactive --manual session.
            if (now > deadline) throw new AssertionError("Timed out at stage " + stage + ", action " + index);
            if (!app.Hb().isLoggedOn()) return;
            if (freshOpening && app.Dp() != null && app.Dp().bagId == 0) {
                if (openingCreation == null) {
                    openingCreation = new Confirm();
                    ((com.threerings.projectx.client.aY) app.Hb().bY(com.threerings.projectx.client.aY.class))
                            .a(
                                    null,
                                    new com.threerings.util.Name("Town-Knight"),
                                    "Gear/Helm/Spiral Sallet (Blue)",
                                    "Gear/Armor/Spiral Culet (Blue)",
                                    null,
                                    null,
                                    "Blue",
                                    1,
                                    com.threerings.projectx.data.ProjectXCodes.KnightHeight.BASE,
                                    com.threerings.projectx.data.ProjectXCodes.EyeType.DEFAULT,
                                    null,
                                    List.of(),
                                    null,
                                    openingCreation);
                    System.out.println("CHECK: native knight creation on a fresh ordinary account");
                } else if (openingCreation.done && openingCreation.reason != null)
                    throw new AssertionError("Native creation refused: " + openingCreation.reason);
                return;
            }
            // Fresh disposable preferences show Uplink automatically. Close that native
            // startup window through its normal API before exercising the controller —
            // except in the mail scenario, which reuses exactly that native window.
            if (!readyRoomMailOnly) {
                var root = app.getRoot();
                if (root != null)
                    for (int window = root.getWindowCount() - 1; window >= 0; window--) {
                        if (root.getWindow(window) instanceof com.threerings.projectx.client.UplinkWindow uplink)
                            uplink.dismiss();
                    }
            }
            if (now - lastStatus > 5_000_000_000L) {
                lastStatus = now;
                Object current = app.GQ();
                System.out.println("STATE: peer=" + peer + " stage=" + stage + " actors=" + authoritative.size()
                        + " view="
                        + (current == null ? "none" : current.getClass().getName()) + " loading="
                        + (app.Hf().mS() || app.GU())
                        + (stage == 20 ? konwayState(viewPawn()) : ""));
            }
            if (exploreOnly) {
                if (!listening) {
                    listening = true;
                    app.Dp().a(new com.threerings.tudey.dobj.a() {
                        public void c(SceneDeltaEvent e) {
                            receive(e);
                        }
                    });
                }
                exploreTick(now);
                return;
            }
            if (missionOnly) {
                if (!listening) {
                    listening = true;
                    app.Dp().a(new com.threerings.tudey.dobj.a() {
                        public void c(SceneDeltaEvent e) {
                            receive(e);
                        }
                    });
                }
                missionTick(now);
                return;
            }
            if (tutorialEntryOnly) {
                if (!listening) {
                    listening = true;
                    app.Dp().a(new com.threerings.tudey.dobj.a() {
                        public void c(SceneDeltaEvent e) {
                            receive(e);
                        }
                    });
                }
                tutorialEntryTick(now);
                return;
            }
            if (readyRoomOnly) {
                if (!listening) {
                    listening = true;
                    app.Dp().a(new com.threerings.tudey.dobj.a() {
                        public void c(SceneDeltaEvent e) {
                            receive(e);
                        }
                    });
                }
                if (campStory && stage >= 2) campStoryTick(new View(app.GQ()), now);
                else if (readyRoomMailOnly) readyRoomMailTick(now);
                else if (readyRoomForgeOnly) readyRoomForgeTick(now);
                else readyRoomTick(now);
                return;
            }
            if (!listening) {
                listening = true;
                app.Dp().a(new com.threerings.tudey.dobj.a() {
                    public void c(SceneDeltaEvent e) {
                        receive(e);
                    }
                });
            }
            if (app.Dp() != null && app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE) {
                if (!initialWorldReturnRequested
                        && !(app.Hf().mS() || app.GU())
                        && Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())) {
                    // The rebuilt ready-room view (client ec) uses the eb controller; its
                    // "town" action is the stock aU.Fj() enter-world call.
                    app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
                    initialWorldReturnRequested = true;
                }
                return;
            }
            if ((rapidOnly || adminToolsOnly) && stage == 0) {
                // The login handshake always places a knight in a town first, but these smoke
                // runs do not play there. Request Training as soon as the initial place move
                // settles, before the Haven pawn is created, so the window goes from login
                // straight to the Training Hall.
                var player = app.Dp();
                if (player != null
                        && player.knight != null
                        && player.zoneId != 0
                        && !app.Hf().mS()
                        && !app.GU()) {
                    app.Hf().bn(294);
                    System.out.println("CHECK: " + (adminToolsOnly ? "admin tools" : "rapid smoke")
                            + " requests Advanced Training as its login scene");
                    started = now;
                    stage = 2;
                }
                return;
            }
            if (!Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())
                    || (app.Hf().mS() || app.GU())) return;
            var view = new View(app.GQ());
            if (view.PO() == null) return;
            if (!layoutVerified && view.PO().acU() instanceof Dungeoneer) {
                // Never validate the server against the probe's own numbers: check the
                // shared table against the client's live encoders and command bindings.
                verifyInputLayout(view);
                layoutVerified = true;
            }
            if (partyHudOnly) {
                partyHudTick(view, now);
                return;
            }
            if (partyLobbyInvite) {
                partyLobbyInviteTick(view, now);
                return;
            }
            if (partyMissionOnly) {
                partyMissionTick(view, now);
                return;
            }
            if (rapidOnly && rapidTick(view, now)) return;
            if (adminToolsOnly && adminTick(view, now)) return;
            if (equipmentGroups) {
                equipmentGroupsTick(view, now);
                return;
            }
            if (itemsOnly) {
                itemsTick(view, now);
                return;
            }
            if (multiplayerOnly) {
                if (sharedWorldOnly) sharedWorldTick(view, now);
                else multiplayerTick(view, now);
                return;
            }
            if (peer) {
                peerTick(view);
                return;
            }
            if (townDialogsOnly) {
                townDialogsTick(view, now);
                return;
            }
            if (boxesOnly) {
                boxesTick(now);
                return;
            }
            if (depotOnly) {
                depotTick(view, now);
                return;
            }
            if (hazardsOnly) {
                hazardsTick(view, now);
                return;
            }
            if (stage >= 3 && stage <= 6 && GLFW.glfwGetWindowAttrib(app.getWindow(), GLFW.GLFW_FOCUSED) == 0) {
                // A windowed test client can lose focus to the owner's desktop. Request it
                // again; the stock client stops animation/input sampling in the background,
                // so give up only if the window stays unfocused for ten seconds.
                if (focusLostAt == 0) focusLostAt = now;
                if (now - focusRequestedAt > 1_000_000_000L) {
                    GLFW.glfwFocusWindow(app.getWindow());
                    focusRequestedAt = now;
                }
                if (now - focusLostAt > 10_000_000_000L)
                    throw new AssertionError(
                            "Keep the disposable combat test window focused; the stock background cap prevents animation/input sampling");
            } else {
                focusLostAt = 0;
            }
            if (stage == 0) {
                if (arsenalBlinkOnly || healthOnly) {
                    GLFW.glfwSetWindowSizeLimits(app.getWindow(), 1280, 800, GLFW.GLFW_DONT_CARE, GLFW.GLFW_DONT_CARE);
                    GLFW.glfwSetWindowSize(app.getWindow(), 1280, 900);
                    GLFW.glfwMaximizeWindow(app.getWindow());
                }
                if (arsenalBlinkOnly && !app.Hq().Uf())
                    throw new AssertionError("Solo Town commands incorrectly require mission-abandonment confirmation");
                GLFW.glfwFocusWindow(app.getWindow());
                started = now;
                if (playabilityOnly) {
                    // A Haven instance announces its party of one, so the stock /training command
                    // asks before abandoning that seat. Answer as the dialog's own "don't ask
                    // again" checkbox would, exactly as the /haven return below does.
                    com.threerings.projectx.client.ProjectXPrefs.a(
                            com.threerings.projectx.client.ProjectXPrefs.ConfirmPrompt.ABANDON_PARTY, false);
                    app.Hc().a(null, "/training", false);
                    System.out.println("CHECK: native /training command from Haven");
                    stage = 2;
                } else if (arsenalBlinkOnly || dialogueOnly || vortexShieldOnly || healthOnly || movementOnly) {
                    app.Hf().bn(294);
                    stage = 2;
                } else stage = 1;
                return;
            }
            if (arsenalBlinkOnly && stage == 43 && view.sceneId() == 1) {
                if (!app.Hq().Uf()) throw new AssertionError("Returning to Haven retained a solo mission party");
                app.Hc().a(null, "/training", false);
                blinkHidden = blinkVisible = false;
                started = now;
                stage = 45;
                return;
            }
            if (arsenalBlinkOnly && (view.sceneId() == 294 || view.sceneId() == 318) && stage >= 2) {
                arsenalBlinkTick(view, now);
                return;
            }
            if (arsenalBlinkOnly && stage >= 43) {
                if (now - started > 10_000_000_000L)
                    throw new AssertionError("Native town/training command round trip timed out");
                return;
            }
            if (healthOnly && view.sceneId() == 294 && stage >= 2) {
                healthTick(view, now);
                return;
            }
            if (vortexShieldOnly && view.sceneId() == 294 && stage >= 2) {
                vortexShieldTick(view, now);
                return;
            }
            if (stage == 1 && now - started > 5_000_000_000L) {
                if (GLFW.glfwGetWindowAttrib(app.getWindow(), GLFW.GLFW_FOCUSED) == 0)
                    throw new AssertionError("Disposable primary client must be focused for native town input");
                if (authoritative.values().stream()
                        .noneMatch(a ->
                                a.vP() != app.Dp().pawnId && a instanceof com.threerings.projectx.data.actor.Knight))
                    return;
                capture("haven");
                moveY = view.PO().acU().tQ().y;
                moveNorth(view, true);
                started = now;
                stage = 13;
                return;
            }
            if (stage == 13 && now - started > 1_500_000_000L) {
                moveNorth(view, false);
                started = now;
                stage = 14;
                return;
            }
            if (stage == 14 && now - started > 15_000_000_000L) {
                var own = authoritative.get(app.Dp().pawnId);
                throw new AssertionError(
                        "Peer did not render town movement; primary actor=" + (own == null ? "missing" : own.tQ()));
            }
            if (stage == 14 && Files.isRegularFile(output.resolve("peer/peer-movement"))) {
                var own = authoritative.get(app.Dp().pawnId);
                if (own == null || own.tQ().y < moveY + 2)
                    throw new AssertionError("Town movement did not advance on the modern collision map");
                boolean visible = false;
                for (var actor : authoritative.values())
                    if (actor.vP() != app.Dp().pawnId) {
                        var sprite = view.gk(actor.vP());
                        if (sprite != null
                                && sprite.acL().isVisible()
                                && sprite.acL().getConfig() != null) {
                            var position = sprite.acL().getLocalTransform().tU();
                            visible |= Math.hypot(position.x - actor.tQ().x, position.y - actor.tQ().y) < 1;
                        }
                    }
                if (!visible) throw new AssertionError("Primary client did not render its peer knight");
                capture("haven-shared-movement");
                System.out.println("CHECK: two graphical clients render shared Town Square and replicated movement");
                if (trainingOnly) {
                    app.Hf().bn(294);
                    stage = 2;
                } else {
                    app.Hf().bn(TOUR[tour]);
                    stage = 11;
                }
                return;
            }
            if (stage == 11 && view.sceneId() == TOUR[tour]) {
                started = now;
                stage = 12;
                return;
            }
            if (stage == 12 && view.sceneId() == TOUR[tour] && now - started > 3_000_000_000L) {
                capture("scene-" + TOUR[tour]);
                System.out.println("RENDER: modern scene " + TOUR[tour] + " loaded");
                if (++tour < TOUR.length) {
                    app.Hf().bn(TOUR[tour]);
                    stage = 11;
                } else {
                    app.Hf().bn(294);
                    stage = 2;
                }
                return;
            }
            if (playabilityOnly && stage == 2 && view.sceneId() != 294 && now - started > 30_000_000_000L)
                throw new AssertionError("Native /training did not enter Advanced Training; scene=" + view.sceneId()
                        + " zone=" + app.Dp().zoneId);
            if (stage == 2 && view.sceneId() == 294 && view.PO().acU() instanceof Dungeoneer) {
                var kinds = new HashSet<String>();
                for (var actor : authoritative.values())
                    if (actor.vP() != app.Dp().pawnId)
                        kinds.add(actor.getClass().getSimpleName());
                if (trainingSince == 0) trainingSince = now;
                boolean complete = List.of("Monster", "Stranger", "Trap", "Pickup").stream()
                        .allMatch(kinds::contains);
                if (!complete) {
                    if (now - trainingSince > 10_000_000_000L)
                        throw new AssertionError(
                                "Training Hall is missing native Monster, Stranger, Trap or Pickup actors; saw "
                                        + kinds);
                    return;
                }
                boolean configured = true;
                for (String kind : List.of("Monster", "Stranger", "Trap", "Pickup")) {
                    boolean found = false;
                    for (var actor : authoritative.values())
                        if (actor.getClass().getSimpleName().equals(kind)) {
                            var sprite = view.gk(actor.vP());
                            if (sprite != null && sprite.acL().getConfig() != null) {
                                found = true;
                                break;
                            }
                        }
                    configured &= found;
                }
                if (!configured) {
                    if (now - trainingSince > 10_000_000_000L)
                        throw new AssertionError("Training actors did not initialize native sprites");
                    return;
                }
                System.out.println(
                        "CHECK: Training Hall renders Monster, Stranger (Konway), Trap and Pickup actor sprites");
                started = now;
                stage = 3;
                return;
            }
            if (stage == 3 && now - started > 2_000_000_000L) {
                capture("training-idle");
                moveX = view.PO().acU().tQ().x;
                moveY = view.PO().acU().tQ().y;
                moveNorth(view, true);
                started = now;
                stage = 8;
                return;
            }
            if (stage == 8 && now - started > 1_000_000_000L) {
                moveNorth(view, false);
                started = now;
                stage = 9;
                return;
            }
            if (stage == 9 && now - started > 1_000_000_000L) {
                var server = authoritative.get(app.Dp().pawnId);
                if (server == null || server.tQ().y < moveY + 2)
                    throw new AssertionError(
                            "Native movement did not reach the training corridor away from its south exit");
                capture("training-movement");
                System.out.println("CHECK: native controlled movement and authoritative position");
                if (movementOnly) {
                    stage = 4;
                    return;
                }
                var stranger = authoritative.values().stream()
                        .filter(a -> a instanceof com.threerings.projectx.data.actor.Stranger)
                        .filter(a -> a.PF().getName().equals("Character/NPC/Advanced Training Gym/Greeter"))
                        .filter(a -> Math.hypot(a.tQ().x - 5.818864, a.tQ().y - 2.6403537) < .05)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError(
                                "Authored Konway actor is missing from its verified Training Hall position"));
                konwayActor = stranger.vP();
                trainingMap = SceneCatalog.load(Path.of("content/maps")).scene(294);
                konwayRoute = routeTo(trainingMap, server.tQ().x, server.tQ().y, stranger.tQ().x, stranger.tQ().y);
                konwayRouteIndex = 0;
                konwayStarted = now;
                stage = 20;
                return;
            }
            if (stage == 20) {
                var own = authoritative.get(app.Dp().pawnId);
                var npc = authoritative.get(konwayActor);
                if (own == null || npc == null)
                    throw new AssertionError("Training actors disappeared while approaching Konway");
                if (now - konwayStarted > 45_000_000_000L)
                    throw new AssertionError(
                            "Native Training movement timed out approaching Konway" + konwayState(own));
                if (konwayRouteIndex < konwayRoute.size()) {
                    float[] point = konwayRoute.get(konwayRouteIndex);
                    float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                    if (Math.hypot(dx, dy) < .30) {
                        konwayRouteIndex++;
                        moveToward(view, 0, 0, false);
                        return;
                    }
                    moveToward(view, dx, dy, true);
                    return;
                }
                // The final native movement intent faces the authored Stranger; it also
                // closes the last few centimetres needed by the stock interaction range.
                float dx = npc.tQ().x - own.tQ().x, dy = npc.tQ().y - own.tQ().y;
                Object interaction = field(own, "_actionEntity").get(own);
                if (interaction instanceof com.threerings.tudey.data.EntityKey.Actor key && key.vP() == konwayActor) {
                    moveToward(view, dx, dy, false);
                    flags(view, InputBits.ACTION);
                    started = now;
                    stage = 21;
                    return;
                }
                if (Math.hypot(dx, dy) > .82) moveToward(view, dx, dy, true);
                else moveToward(view, dx, dy, false);
                return;
            }
            if (stage == 21) {
                var dialog = app.Dp().sceneDialog;
                if (dialog instanceof com.threerings.projectx.data.ConversationDialogInfo info) {
                    flags(view, 0);
                    if (!"n.atg_greeter".equals(info.name) || info.responses == null || info.responses.length != 2)
                        throw new AssertionError("Unexpected native Konway opening dialog: " + info.name + " responses="
                                + Arrays.toString(info.responses));
                    if (dialogueOnly && !info.message.equals("r.atg_greeter_2a"))
                        throw new AssertionError("Edited YAML sentence did not reach the stock client");
                    initialConversationMessage = info.message;
                    started = now;
                    stage = 24;
                    return;
                }
                if (now - started > 8_000_000_000L)
                    throw new AssertionError("Native interaction did not open Konway's ConversationDialogInfo");
                return;
            }
            if (stage == 24 && now - started > 600_000_000L) {
                if (!(app.Dp().sceneDialog instanceof com.threerings.projectx.data.ConversationDialogInfo info)
                        || !Objects.equals(info.message, initialConversationMessage))
                    throw new AssertionError("Konway opening dialog changed before its native capture");
                capture("training-konway-dialog");
                conversationResponse = new Confirm();
                info.conversationService.f(0, conversationResponse);
                started = now;
                stage = 22;
                return;
            }
            if (stage == 22) {
                if (conversationResponse.reason != null)
                    throw new AssertionError("Konway response refused: " + conversationResponse.reason);
                if (!conversationResponse.done) return;
                if (app.Dp().sceneDialog instanceof com.threerings.projectx.data.ConversationDialogInfo next
                        && !Objects.equals(next.message, initialConversationMessage)) {
                    if (now - started < 600_000_000L) return;
                    if (next.responses == null || next.responses.length != 1)
                        throw new AssertionError("Konway's authored part 2a response list changed");
                    capture("training-konway-followup");
                    Object place = field(app.GQ(), "cbu").get(app.GQ());
                    if (!(place instanceof com.threerings.projectx.data.ProjectXSceneObject scene))
                        throw new AssertionError("Missing native Training scene service");
                    scene.projectXSceneService.Q(app.Dp().sceneDialogCreated);
                    started = now;
                    stage = 23;
                    return;
                }
                if (now - started > 8_000_000_000L)
                    throw new AssertionError("Native Konway first response did not reach the authored follow-up node");
                return;
            }
            if (stage == 23) {
                if (app.Dp().sceneDialog != null && now - started > 5_000_000_000L)
                    throw new AssertionError("Native scene service did not close Konway dialog");
                if (app.Dp().sceneDialog == null && now - started > 250_000_000L) {
                    System.out.println(
                            "CHECK: native Konway approach, interaction, first response, part 2a and scene-service close");
                    if (dialogueOnly) {
                        passed = done = true;
                        System.out.println(
                                "PASS: stock graphical YAML dialogue edit, Konway interaction, response transition and native close");
                        app.shutdown();
                        return;
                    }
                    var own = authoritative.get(app.Dp().pawnId);
                    konwayRoute = routeTo(trainingMap, own.tQ().x, own.tQ().y, moveX, moveY + 3);
                    konwayRouteIndex = 0;
                    konwayStarted = now;
                    stage = 26;
                }
                return;
            }
            if (stage == 26) {
                var own = authoritative.get(app.Dp().pawnId);
                if (now - konwayStarted > 45_000_000_000L)
                    throw new AssertionError("Native movement did not return from Konway");
                if (konwayRouteIndex < konwayRoute.size()) {
                    var point = konwayRoute.get(konwayRouteIndex);
                    float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                    if (Math.hypot(dx, dy) < .30) {
                        konwayRouteIndex++;
                        moveToward(view, 0, 0, false);
                    } else moveToward(view, dx, dy, true);
                    return;
                }
                System.out.println("CHECK: returned to the safe Training corridor after Konway");
                vialSearchSince = now;
                stage = 27;
                return;
            }
            if (stage == 27) {
                if (vialItemConfig != null && findItemId(vialItemConfig) != 0) {
                    assignVialQuickbar(now);
                    return;
                }
                if (now - vialSearchSince > 15_000_000_000L)
                    throw new AssertionError("No native Training Vial pickup became available");
                var own = authoritative.get(app.Dp().pawnId);
                var pickup = authoritative.values().stream()
                        .filter(a -> a.getClass().getSimpleName().equals("Pickup"))
                        .filter(a -> a.PF().getName().startsWith("Item/Pickups/Vial/"))
                        .filter(a -> (Math.abs(Math.abs(a.tQ().x) - 9.5) < .1
                                        || Math.abs(Math.abs(a.tQ().x) - 18.5) < .1)
                                && List.of(.5, 2.5, 4.5, -1.5).stream().anyMatch(y -> Math.abs(a.tQ().y - y) < .1))
                        .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                        .orElse(null);
                if (pickup == null) return;
                vialPickupActor = pickup.vP();
                vialItemConfig = pickup.PF().getName().replaceFirst("^Item/Pickups/", "Pickup/");
                vialCountBefore = itemCount(vialItemConfig);
                vialItemId = 0;
                konwayRoute = routeTo(trainingMap, own.tQ().x, own.tQ().y, pickup.tQ().x, pickup.tQ().y);
                konwayRouteIndex = 0;
                konwayStarted = now;
                stage = 28;
                return;
            }
            if (stage == 28) {
                var own = authoritative.get(app.Dp().pawnId);
                var pickup = authoritative.get(vialPickupActor);
                if (now - konwayStarted > 45_000_000_000L)
                    throw new AssertionError("Native movement timed out approaching Training Vial");
                if (findItemId(vialItemConfig) != 0) {
                    assignVialQuickbar(now);
                    return;
                }
                if (pickup == null) {
                    stage = 27;
                    vialSearchSince = now;
                    return;
                }
                if (konwayRouteIndex < konwayRoute.size()) {
                    var point = konwayRoute.get(konwayRouteIndex);
                    float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                    if (Math.hypot(dx, dy) < .30) {
                        konwayRouteIndex++;
                        moveToward(view, 0, 0, false);
                    } else moveToward(view, dx, dy, true);
                    return;
                }
                float dx = pickup.tQ().x - own.tQ().x, dy = pickup.tQ().y - own.tQ().y;
                if (Math.hypot(dx, dy) > .70) {
                    moveToward(view, dx, dy, true);
                    return;
                }
                moveToward(view, 0, 0, false);
                assignVialQuickbar(now);
                return;
            }
            if (stage == 29) {
                if (vialQuickbarReply.reason != null)
                    throw new AssertionError("Move Vial to quickbar slot 3 refused: " + vialQuickbarReply.reason);
                if (!vialQuickbarReply.done || app.Dp().quickbar[3] != vialItemId) {
                    if (now - started > 8_000_000_000L)
                        throw new AssertionError("Native quickbar did not assign the picked Vial to slot 3");
                    return;
                }
                if (vialQuickbarSettled == 0) {
                    vialQuickbarSettled = now;
                    return;
                }
                if (now - vialQuickbarSettled < 1_000_000_000L) return;
                Object hud = view.value().getClass().getMethod("JX").invoke(view.value());
                // The dungeon HUD keeps its QuickbarPanel directly; the container field it is
                // parented to no longer exposes it on the 2026-12-22 client.
                Object panel = field(hud, "aVG").get(hud);
                var party = (com.threerings.projectx.dungeon.data.PartyObject)
                        app.Hq().Ds();
                System.out.println("QUICKBAR: hud=" + hud.getClass().getName() + " panel=" + panel + " member="
                        + app.Hq().Ua() + " pickups=" + (party == null ? "no-party" : party.hasPickups) + " oid="
                        + app.Dp().partyOid);
                if (!(panel instanceof com.threerings.projectx.dungeon.client.QuickbarPanel bar)
                        || !bar.isVisible()
                        || bar.getParent() == null)
                    throw new AssertionError("Native QuickbarPanel is not attached and visible after vial assignment");
                capture("training-vial-quickbar");
                System.out.println("CHECK: native Vial pickup and four-slot quickbar assignment, id=" + vialItemId);
                vialUseReply = new Confirm();
                app.Hb().bY(com.threerings.projectx.item.client.N.class).a(vialItemId, (Object) null, vialUseReply);
                started = now;
                stage = 30;
                return;
            }
            if (stage == 30) {
                if (vialUseReply.reason != null)
                    throw new AssertionError("Native Vial use refused: " + vialUseReply.reason);
                var own = authoritative.get(app.Dp().pawnId);
                if (vialUseReply.done
                        && own instanceof Dungeoneer knight
                        && field(knight, "_lift").getInt(knight) != 0
                        && knight.amN() == 269) {
                    capture("training-vial-held");
                    vialLiftActor = field(knight, "_lift").getInt(knight);
                    flags(view, InputBits.ACTION);
                    started = now;
                    stage = 31;
                    return;
                }
                if (now - started > 8_000_000_000L)
                    throw new AssertionError("Native Vial did not enter held activity 269 with a lift id");
                return;
            }
            if (stage == 31 && now - started > 180_000_000L) {
                flags(view, 0);
                stage = 32;
            }
            // Observe from the first throw frame: a nearby wall can shatter a
            // correctly thrown vial before the 180 ms input press has ended.
            if (stage == 31 || stage == 32) {
                var own = authoritative.get(app.Dp().pawnId);
                Actor thrown = null;
                for (var actor : authoritative.values())
                    if (actor.vP() == vialLiftActor
                            && actor instanceof com.threerings.projectx.dungeon.data.actor.DungeonLift
                            && actor.PF().getName().equals("Dynamic/Lift Objects/Throwing Vial")
                            && actor.bT(com.threerings.tudey.data.actor.Mobile.MOVING)
                            && field(actor, "_faction").getInt(actor) == app.Dp().pawnId) {
                        thrown = actor;
                        break;
                    }
                if (thrown != null) {
                    var sprite = view.gk(thrown.vP());
                    if (sprite == null || sprite.acL().getConfig() == null)
                        throw new AssertionError("Thrown native Vial has no rendered sprite");
                    if (own instanceof Dungeoneer knight
                            && field(knight, "_lift").getInt(knight) == 0) {
                        flags(view, 0);
                        if (!vialThrownCaptured) {
                            vialLiftActor = thrown.vP();
                            capture("training-vial-thrown");
                            vialThrownCaptured = true;
                        }
                        started = now;
                        stage = 34;
                        return;
                    }
                }
                if (now - started > 8_000_000_000L)
                    throw new AssertionError(
                            "Native throw did not create a faction-owned Dynamic/Lift Objects/Throwing Vial actor");
                return;
            }
            if (stage == 34) {
                if (itemCount(vialItemConfig) != vialCountBefore - 1) {
                    if (now - started > 8_000_000_000L)
                        throw new AssertionError("Native Vial use did not consume exactly one item");
                    return;
                }
                System.out.println("CHECK: native Vial hold/throw, DungeonLift flags and faction, one item consumed");
                var own = authoritative.get(app.Dp().pawnId);
                var pos = own.tQ();
                // Return to the open spawn room rather than the narrow corridor north of it:
                // the desk beyond the corridor can destroy fast projectiles before their view
                // sprites are configured, while this spot has clear lines north and east.
                konwayRoute = routeTo(trainingMap, pos.x, pos.y, moveX, moveY);
                konwayRouteIndex = 0;
                konwayStarted = now;
                stage = 33;
                return;
            }
            if (stage == 33) {
                var own = authoritative.get(app.Dp().pawnId);
                if (now - konwayStarted > 45_000_000_000L)
                    throw new AssertionError("Native movement did not return from the Vial pickup");
                if (konwayRouteIndex < konwayRoute.size()) {
                    var point = konwayRoute.get(konwayRouteIndex);
                    float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                    if (Math.hypot(dx, dy) < .30) {
                        konwayRouteIndex++;
                        moveToward(view, 0, 0, false);
                    } else moveToward(view, dx, dy, true);
                    return;
                }
                moveNorth(view, false);
                stage = 4;
                return;
            }
            if (stage == 15) {
                var own = authoritative.get(app.Dp().pawnId);
                if (own == null) throw new AssertionError("Training rider disappeared while positioning");
                if (now - actionPositionStarted > 45_000_000_000L)
                    throw new AssertionError("Native movement did not reach the projectile staging position"
                            + konwayState(own));
                if (actionRouteIndex < actionRoute.size()) {
                    var point = actionRoute.get(actionRouteIndex);
                    float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                    if (Math.hypot(dx, dy) < .30) {
                        actionRouteIndex++;
                        moveToward(view, 0, 0, false);
                    } else moveToward(view, dx, dy, true);
                    return;
                }
                float dx = moveX - own.tQ().x, dy = moveY - own.tQ().y;
                if (Math.hypot(dx, dy) >= .30) {
                    moveToward(view, dx, dy, true);
                    return;
                }
                moveToward(view, 0, 0, false);
                started = now;
                stage = 16;
                return;
            }
            if (stage == 16) {
                var action = actions.get(index);
                boolean north = action.name.equals("blitz-needle");
                if (north) moveNorth(view, false);
                else moveEast(view, false);
                var own = authoritative.get(app.Dp().pawnId);
                if (own == null) return;
                float target = north ? (float) (Math.PI / 2) : 0f;
                float difference = (float) Math.atan2(Math.sin(own.tR() - target), Math.cos(own.tR() - target));
                if (now - started >= 250_000_000L && Math.abs(difference) <= .12f) {
                    actionPositioned = true;
                    stage = 4;
                    return;
                }
                if (now - started > 5_000_000_000L)
                    throw new AssertionError(action.name + " did not settle at its native firing heading; rotation="
                            + own.tR() + " target=" + target);
                return;
            }
            if (stage == 17 && now - started > 700_000_000L) {
                moveEast(view, false);
                started = now;
                needleFacingReady = true;
                stage = 18;
                return;
            }
            if (stage == 18 && now - started > 500_000_000L) {
                stage = 4;
                return;
            }
            if (stage == 4) {
                if (index == actions.size()) {
                    capture("training-complete");
                    if (rapidOnly) {
                        System.out.println(
                                "CHECK: rapid weapon/shield action sweep completed " + RAPID_ACTIONS.size() + " cases");
                        index = 0;
                        started = now;
                        stage = 60;
                        return;
                    }
                    if (playabilityOnly) {
                        System.out.println("CHECK: native /haven command after Training combat");
                        // The stock client asks before abandoning the party; the disposable probe
                        // answers as the dialog's own "don't ask again" checkbox would.
                        com.threerings.projectx.client.ProjectXPrefs.a(
                                com.threerings.projectx.client.ProjectXPrefs.ConfirmPrompt.ABANDON_PARTY, false);
                        app.Hc().a(null, "/haven", false);
                        started = now;
                        stage = 40;
                        return;
                    }
                    if (trainingOnly) {
                        finishImages();
                        Files.writeString(output.resolve("primary-complete"), "");
                        passed = done = true;
                        System.out.println(
                                movementOnly
                                        ? "PASS: stock graphical Training movement, sword lunge and dodge with native impulse guards and settled prediction"
                                        : "PASS: two stock graphical clients, focused Training Hall actors and native combat actions including Blitz Needle normal/charged projectiles");
                        app.shutdown();
                    } else {
                        app.Hf().bn(1);
                        stage = 7;
                    }
                    return;
                }
                var action = actions.get(index);
                if (action.projectile && !actionPositioned) {
                    if (trainingMap == null)
                        throw new AssertionError("Training collision map missing before projectile positioning");
                    var own = authoritative.get(app.Dp().pawnId);
                    if (own == null) throw new AssertionError("Training rider disappeared before projectile positioning");
                    actionRoute = walkRoute(
                            trainingMap,
                            own.tQ().x,
                            own.tQ().y,
                            moveX,
                            moveY,
                            (px, py) -> Math.hypot(px - moveX, py - moveY) <= .30,
                            null);
                    if (actionRoute == null)
                        throw new AssertionError("No collision-walkable native route from " + own.tQ()
                                + " to projectile staging position " + moveX + "," + moveY);
                    actionRouteIndex = 0;
                    actionPositionStarted = now;
                    stage = 15;
                    return;
                }
                if (action.name.equals("blitz-needle-charge") && !needleFacingReady) {
                    moveEast(view, true);
                    started = now;
                    stage = 17;
                    return;
                }
                equip = new Confirm();
                long id = 0;
                for (var item : app.Dp().items)
                    if (item.c(app).getName().equals(action.weapon)) {
                        id = item.acC();
                        break;
                    }
                if (id == 0) throw new AssertionError("Missing seeded weapon " + action.weapon);
                app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, 6, equip);
                started = now;
                stage = 5;
                return;
            }
            if (stage == 5) {
                if (!equip.done) return;
                if (equip.reason != null) throw new AssertionError("Equip refused: " + equip.reason);
                var weapon =
                        (Item) field(view.PO().acU(), "_weapon").get(view.PO().acU());
                Object impl = view.PO().implementation();
                var renderedWeapon = (Item) field(impl, "_weapon").get(impl);
                if (weapon == null
                        || !weapon.c(app).getName().equals(actions.get(index).weapon)
                        || renderedWeapon == null
                        || !renderedWeapon.c(app).getName().equals(actions.get(index).weapon)) {
                    if (now - started > 5_000_000_000L)
                        throw new AssertionError(
                                "Actor/sprite weapon did not converge to " + actions.get(index).weapon);
                    return;
                }
                var body = (com.threerings.config.ConfigReference<?>)
                        view.PO().acU().PF().lh().get("Model");
                if (body == null
                        || body.lh().containsKey("Weapon")
                        || body.lh().containsKey("Shield")
                        || body.lh().containsKey("Weapon Idle"))
                    throw new AssertionError("Interior base model duplicates held equipment");
                activities.clear();
                renderedActivities.clear();
                animations.clear();
                capturedProjectiles.clear();
                projectileCandidates.clear();
                expectedTransients.clear();
                frames = 0;
                burstFrames = 0;
                projectile = false;
                released = false;
                aftermath = false;
                lastAnimation = "";
                previousActors.clear();
                previousActors.addAll(authoritative.keySet());
                actionStamp = lastStamp;
                requiredStarted = Integer.MAX_VALUE;
                started = now;
                nextFrame = now + 60_000_000L;
                flags(view, actions.get(index).flags);
                stage = 6;
                System.out.println("ACTION: " + actions.get(index).name);
                return;
            }
            if (stage == 6) {
                var action = actions.get(index);
                int elapsed = (int) ((now - started) / 1_000_000L);
                if (!released && elapsed >= action.held) {
                    flags(view, 0);
                    released = true;
                    frames = 0;
                    nextFrame = now + 60_000_000L;
                }
                var own = view.PO();
                int activity = ((Dungeoneer) own.acU()).amN();
                var names = new TreeSet<String>();
                playing(own.acL(), names, 0);
                String state = activity + ":" + names;
                if (!state.equals(lastAnimation)) {
                    System.out.println("ANIMATION: " + action.name + " " + elapsed + "ms " + state);
                    lastAnimation = state;
                }
                if (activity != 0) {
                    // The action animation may live on a held-weapon attachment rather than the
                    // base actor model, so the rapid sweep also accepts any playing non-idle
                    // animation as render evidence before the stricter activity-registry probe.
                    animations.addAll(names);
                    boolean rendered = activityPlaying(own, activity)
                            || rapidOnly && names.stream().anyMatch(name -> !idleAnimation(name));
                    if (rendered && renderedActivities.add(activity)) capture(action.name + "-activity-" + activity);
                }
                // Activity/animation assertions still run on every sample. Bound
                // retained full-resolution frames per press/release phase too.
                if (!rapidOnly && now >= nextFrame && frames < 3) {
                    capture(action.name
                            + (released ? "-release-" : "-")
                            + String.format(Locale.ROOT, "%02d", frames++));
                    nextFrame = now + 300_000_000L;
                }
                if (!aftermath && action.name.equals("bomb-charge") && elapsed > action.held + 1800) {
                    capture("bomb-charge-aftermath");
                    aftermath = true;
                }
                if (action.name.equals("combuster-charge")
                        && burstFrames < 3
                        && elapsed > action.held + 1100 + 300 * burstFrames)
                    capture("combuster-bursts-" + burstFrames++);
                // A held gun press fires normally before entering charge. Only
                // projectiles born after the required release activity qualify.
                // A newly spawned projectile can reach the client before its interpolated
                // actor time and be removed from the authoritative set while the view sprite is
                // still being configured, so retain matching candidates across frames.
                for (var candidate : authoritative.values())
                    if (activities.contains(action.required)
                            && requiredStarted != Integer.MAX_VALUE
                            && !previousActors.contains(candidate.vP())
                            && candidate.amQ() >= Math.max(actionStamp, requiredStarted)
                            && Set.of("Bullet", "Bomb", "OrbitalBullet", "CompoundOrbitalBullet")
                                    .contains(candidate.getClass().getSimpleName())
                            && ownedProjectile(candidate, action))
                        projectileCandidates.putIfAbsent(candidate.vP(), (Actor) candidate.copy(null));
                for (var entry : projectileCandidates.entrySet()) {
                    int actorId = entry.getKey();
                    var actor = entry.getValue();
                    var sprite = view.gk(actorId);
                    boolean rendered = sprite != null
                            && sprite.acL().getConfig() != null
                            && sprite.acL().isVisible();
                    boolean transientVisible = !rendered && transientRendered(view, actorId, actor);
                    if ((rendered || transientVisible) && capturedProjectiles.add(actorId)) {
                        if (action.name.startsWith("blitz-needle")) {
                            var shooter = authoritative.get(app.Dp().pawnId);
                            float facing = shooter.tR(), shot = actor.tR();
                            float difference = (float) Math.atan2(Math.sin(shot - facing), Math.cos(shot - facing));
                            if (needleHeadings.isEmpty()) loadNeedleHeadings();
                            if (needleHeadings.getOrDefault(action.required, List.of()).stream()
                                    .noneMatch(band -> Math.abs(Math.atan2(
                                                    Math.sin(difference - band.rotation()),
                                                    Math.cos(difference - band.rotation())))
                                            <= band.variance() / 2 + .035))
                                throw new AssertionError(action.name + " projectile rotation " + shot
                                        + " does not match native controller facing " + facing
                                        + " and authored spread");
                            if (action.name.equals("blitz-needle")) {
                                needleNormalFacing = facing;
                                needleNormalSeen = true;
                            } else {
                                if (!needleNormalSeen
                                        || Math.abs(Math.atan2(
                                                        Math.sin(facing - needleNormalFacing),
                                                        Math.cos(facing - needleNormalFacing)))
                                                < .5)
                                    throw new AssertionError(
                                            "Blitz Needle normal and charged shots did not use two native controller headings");
                                needleChargedSeen = true;
                            }
                            System.out.println(
                                    "CHECK: " + action.name + " projectile rotation matches native facing " + facing
                                            + " and authored spread");
                        }
                        projectile = true;
                        System.out.println("PROJECTILE: " + action.name + " "
                                + actor.getClass().getSimpleName() + " " + actor.PF());
                        // Validate every projectile, but retain representative
                        // pixels so Needle pellets cannot fill the image-encoding
                        // queue with a full frame for every projectile.
                        if (capturedProjectiles.size() <= (rapidOnly ? 1 : 2))
                            capture(action.name + "-projectile-" + capturedProjectiles.size());
                    }
                }
                var server = authoritative.get(app.Dp().pawnId);
                if (elapsed > action.held + (rapidOnly ? 200 : 2500)
                        && server instanceof Dungeoneer knight
                        && knight.amN() == 0) {
                    // The rapid sweep moves on as soon as the server finished the action and the
                    // client has shown every required signal; it never idles for seconds per case.
                    if (rapidOnly
                            && (!activities.contains(action.required)
                                    || !renderedActivities.contains(action.required)
                                    || action.projectile && !projectile)) {
                        if (elapsed > action.held + (action.projectile ? 6000 : 4000))
                            throw new AssertionError(action.name + " missed authoritative/rendered activity "
                                    + action.required + " or its rendered projectile: " + activities + " / "
                                    + renderedActivities + " / " + projectile);
                        return;
                    }
                    if (!activities.contains(action.required) || !renderedActivities.contains(action.required))
                        throw new AssertionError(action.name + " missed authoritative/rendered activity "
                                + action.required + ": " + activities + " / " + renderedActivities);
                    if (action.projectile && !projectile)
                        throw new AssertionError(action.name + " has no rendered server projectile");
                    if (movementOnly || playabilityOnly) {
                        double drift = Math.hypot(
                                own.acU().tQ().x - server.tQ().x, own.acU().tQ().y - server.tQ().y);
                        if (drift > .05)
                            throw new AssertionError(
                                    action.name + " settled prediction differs from the server by " + drift);
                        System.out.println("CHECK: " + action.name + " settled prediction drift=" + drift);
                    }
                    System.out.println("CHECK: " + action.name + " server=" + activities + " rendered="
                            + renderedActivities + " animations=" + animations);
                    index++;
                    actionPositioned = false;
                    stage = 4;
                    return;
                }
                if (elapsed > action.held + 10000) throw new AssertionError(action.name + " failed to return to idle");
            }
            // The playability smoke returns through the real player command, not a GM scene jump.
            if (stage == 40) {
                if (view.sceneId() != 1) {
                    if (now - started > 30_000_000_000L)
                        throw new AssertionError(
                                "Native /haven did not return to Haven; current scene=" + view.sceneId());
                    return;
                }
                if (view.PO() == null || !(view.PO().acU() instanceof com.threerings.projectx.data.actor.Knight))
                    return;
                if (now - started < 2_000_000_000L) return;
                capture("playability-haven-return");
                finishImages();
                Files.writeString(output.resolve("primary-complete"), "");
                passed = done = true;
                System.out.println(
                        "PASS: stock client plays Haven -> /training -> native actors, movement, conversation, vial pickup/use and sword/gun/bomb combat -> /haven return");
                app.shutdown();
                return;
            }
            // Scene identity changes before its first rendered frame. Let Haven
            // settle before saving the return image and reporting completion.
            if (stage == 7 && view.sceneId() == 1) {
                started = now;
                stage = 10;
                return;
            }
            if (stage == 10 && view.sceneId() == 1 && now - started > 2_000_000_000L) {
                capture("haven-return");
                finishImages();
                Files.writeString(output.resolve("primary-complete"), "");
                passed = done = true;
                System.out.println(
                        "PASS: two stock graphical clients, seven modern Haven scenes and return transitions, eighteen combat actions, native animations and server projectile sprites");
                app.shutdown();
            }
        } catch (Throwable error) {
            try {
                capture("acceptance-failed-stage-" + stage);
            } catch (Throwable ignored) {
            }
            failure = error;
            done = true;
            error.printStackTrace();
            images.shutdown();
            try {
                images.awaitTermination(15, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            images.shutdownNow();
            app.shutdown();
        }
    }

    /**
     * Stock F3 acceptance: open the real admin dashboard, run the stock Sprite Creator for
     * Drakon and the Actor Spawner for a catalogue-supported monster, and prove the client
     * received both results instead of a disconnect or an "unsupported" refusal.
     */
    private boolean adminTick(View view, long now) throws Exception {
        if (stage == 2) {
            if (view.sceneId() != 294
                    || !(view.PO().acU() instanceof Dungeoneer)
                    || app.Hf().mS()
                    || app.GU()
                    || !view.PO().acL().isVisible()
                    || view.PO().acL().getConfig() == null) {
                if (now - started > 25_000_000_000L)
                    throw new AssertionError("Admin tool run did not reach Advanced Training: scene=" + view.sceneId());
                return true;
            }
            capture("admin-training-entry");
            openAdminDashboard();
            System.out.println("CHECK: stock admin dashboard requested with the F3 action");
            started = now;
            stage = 10;
            return true;
        }
        if (stage == 10) {
            var frame = adminDashboard();
            if (frame == null) {
                if (now - started > 20_000_000_000L) throw new AssertionError("Stock admin dashboard did not open");
                return true;
            }
            configureAdminTool(frame, "SpriteCreator", ADMIN_SPRITE, "_create");
            captureWindow("admin-sprite-creator");
            clickAdminTool(frame, "SpriteCreator", "_create");
            System.out.println("CHECK: stock F3 Sprite Creator pressed for " + ADMIN_SPRITE);
            started = now;
            stage = 20;
            return true;
        }
        if (stage == 20) {
            if (!hasSprite(ADMIN_SPRITE)) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("Sprite Creator did not deliver " + ADMIN_SPRITE + " to the client");
                return true;
            }
            captureWindow("admin-sprite-created");
            System.out.println("CHECK: Sprite Creator created " + ADMIN_SPRITE + " without disconnecting");
            var frame = adminDashboard();
            configureAdminTool(frame, "ActorSpawner", ADMIN_MONSTER, "_spawn");
            captureWindow("admin-actor-spawner");
            adminMonstersBefore = adminMonsters();
            clickAdminTool(frame, "ActorSpawner", "_spawn");
            System.out.println("CHECK: stock F3 Actor Spawner pressed for " + ADMIN_MONSTER);
            started = now;
            stage = 30;
            return true;
        }
        if (stage == 30) {
            if (adminMonsters() <= adminMonstersBefore) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("Actor Spawner did not create " + ADMIN_MONSTER
                            + " as " + ADMIN_MONSTER_ACTOR + " (live monsters: " + adminMonsterNames()
                            + "; see the disposable server log for the refusal)");
                return true;
            }
            capture("admin-actor-spawned");
            captureWindow("admin-actor-spawned-dashboard");
            finishImages();
            Files.writeString(output.resolve("primary-complete"), "");
            passed = done = true;
            System.out.println("PASS: stock F3 admin dashboard, Sprite Creator (" + ADMIN_SPRITE
                    + ") and Actor Spawner (" + ADMIN_MONSTER + " -> " + ADMIN_MONSTER_ACTOR
                    + ") completed through the real client UI with live state published");
            app.shutdown();
            return true;
        }
        return false;
    }

    /**
     * The stock ActorSpawner offers the scene actor config, and the client's native monster for the
     * catalogued {@code chromalisk_whelp} type is published as its first actor config.
     */
    private static final String ADMIN_SPRITE = "Drakon, Divine",
            ADMIN_MONSTER = "Character/NPC/Monster/Beast/Chromalisk/Chromalisk Whelp (Intro)",
            ADMIN_MONSTER_ACTOR = "Character/NPC/Monster/Beast/Chromalisk/Chromalisk Whelp (TG)";

    /**
     * Invoke the stock dashboard action ({@code am.DL}) that the F3 release calls, after the
     * same stock permission gate ({@code PlayerObject.a(AdminCodes.awe)}) the key binding uses.
     */
    private void openAdminDashboard() throws Exception {
        Object controls = null;
        for (Class<?> type = app.getClass(); type != null && controls == null; type = type.getSuperclass())
            for (Field candidate : type.getDeclaredFields())
                if (candidate.getType() == com.threerings.projectx.client.am.class) {
                    candidate.setAccessible(true);
                    controls = candidate.get(app);
                    if (controls != null) break;
                }
        if (controls == null) throw new AssertionError("Stock admin key controller is missing");
        if (!app.b(com.threerings.projectx.admin.data.a.awe, controls))
            throw new AssertionError("GM account lacks the stock admin dashboard permission");
        Method action = null;
        for (Class<?> type = controls.getClass(); type != null && action == null; type = type.getSuperclass())
            try {
                action = type.getDeclaredMethod("DL");
            } catch (NoSuchMethodException ignored) {
            }
        if (action == null) throw new AssertionError("Stock admin dashboard action is missing");
        action.setAccessible(true);
        action.invoke(controls);
    }

    /** The stock dashboard is an anonymous AdminDashboard opened by the F3 action. */
    private Window adminDashboard() {
        for (var window : Window.getWindows())
            if (window.isVisible() && window instanceof com.threerings.projectx.admin.client.AdminDashboard)
                return window;
        return null;
    }

    /** Select the stock tool, then the config tree node, exactly as an operator would. */
    private void configureAdminTool(Window frame, String toolName, String reference, String buttonField)
            throws Exception {
        onEdt(() -> {
            try {
                Object tool = adminTool(frame, toolName);
                ((JComboBox<?>) field(frame, "_tools").get(frame)).setSelectedItem(tool);
                var tree = (javax.swing.JTree) field(tool, "_tree").get(tool);
                if (!selectTreeNode(tree, reference))
                    throw new AssertionError("Stock admin tool tree is missing " + reference);
                if (!((JButton) field(tool, buttonField).get(tool)).isEnabled())
                    throw new AssertionError("Stock admin tool refused " + reference);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    /** Expand the whole config tree and select the node whose hierarchical name matches. */
    private static boolean selectTreeNode(javax.swing.JTree tree, String reference) throws Exception {
        // ConfigTree loads child groups on expansion, so expand until no new rows appear.
        for (int pass = 0, rows; pass < 10; pass++) {
            rows = tree.getRowCount();
            for (int row = 0; row < rows; row++) tree.expandRow(row);
            if (tree.getRowCount() == rows) break;
        }
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            Object node = path.getLastPathComponent();
            String name = (String) node.getClass().getMethod("getName").invoke(node);
            if (reference.equals(name)) {
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
                return true;
            }
        }
        return false;
    }

    private void clickAdminTool(Window frame, String toolName, String buttonField) throws Exception {
        onEdt(() -> {
            try {
                Object tool = adminTool(frame, toolName);
                ((JButton) field(tool, buttonField).get(tool)).doClick();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    private static Object adminTool(Window frame, String name) throws Exception {
        var tools = (JComboBox<?>) field(frame, "_tools").get(frame);
        for (int i = 0; i < tools.getItemCount(); i++) {
            Object item = tools.getItemAt(i);
            if (item.getClass().getSimpleName().equals(name)) return item;
        }
        throw new AssertionError("Stock admin tool is missing: " + name);
    }

    private static void onEdt(Runnable action) throws Exception {
        Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable problem) {
                failure[0] = problem;
            }
        });
        if (failure[0] instanceof Exception problem) throw problem;
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    /** The dashboard is a separate Swing window, so the GL framebuffer cannot show it. */
    private void captureWindow(String name) throws Exception {
        if (noCapture) return;
        var frame = adminDashboard();
        if (frame == null) throw new AssertionError("Admin dashboard closed before capture: " + name);
        var image = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
        onEdt(() -> {
            var graphics = image.createGraphics();
            try {
                frame.printAll(graphics);
            } finally {
                graphics.dispose();
            }
        });
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
    }

    private boolean hasSprite(String config) {
        if (app.Dp() == null || app.Dp().sprites == null) return false;
        for (var sprite : app.Dp().sprites) if (sprite.PF().getName().equals(config)) return true;
        return false;
    }

    private int adminMonsters() {
        return (int) authoritative.values().stream()
                .filter(actor -> actor.getClass().getSimpleName().equals("Monster"))
                .filter(actor -> actor.PF().getName().equals(ADMIN_MONSTER_ACTOR))
                .count();
    }

    private String adminMonsterNames() {
        return authoritative.values().stream()
                .filter(actor -> actor.getClass().getSimpleName().equals("Monster"))
                .map(actor -> actor.PF().getName())
                .toList()
                .toString();
    }

    private boolean rapidTick(View view, long now) throws Exception {
        if (stage == 2) {
            if (view.sceneId() != 294
                    || !(view.PO().acU() instanceof Dungeoneer)
                    || app.Hf().mS()
                    || app.GU()) {
                if (now - started > 25_000_000_000L)
                    throw new AssertionError(
                            "Direct scene jump did not reach Advanced Training: scene=" + view.sceneId());
                return true;
            }
            if (!view.PO().acL().isVisible() || view.PO().acL().getConfig() == null) {
                if (now - started > 15_000_000_000L)
                    throw new AssertionError("Rapid smoke knight sprite did not initialize");
                return true;
            }
            if (rapidCube() == null) {
                if (now - started > 15_000_000_000L)
                    throw new AssertionError("Rapid fixture Training Cube did not spawn north of the entrance");
                return true;
            }
            capture("rapid-training-entry");
            System.out.println("CHECK: direct scene jump renders the Training Hall and the rapid fixture cube");
            rapidEquipmentIndex = 0;
            rapidSpriteIndex = 0;
            started = now;
            stage = 50;
            return true;
        }
        if (stage == 50) {
            if (rapidEquipmentIndex == RAPID_EQUIPMENT.size()) {
                System.out.println("CHECK: rapid arm/" + RAPID_EQUIPMENT.size()
                        + " armor/shield equips applied through the native item service");
                // The authored entrance faces the south exit drop. Face the corridor before the
                // sweep so the dodge action rolls north instead of off the entrance ledge.
                moveNorth(view, false);
                rapidEquipmentIndex = 0;
                index = 0;
                started = now;
                stage = 4;
                return true;
            }
            var group = RAPID_EQUIPMENT.get(rapidEquipmentIndex);
            long id = findItemId(group.item);
            if (id == 0) throw new AssertionError("Missing seeded " + group.item);
            if (!rapidEquipmentRequested) {
                equip = new Confirm();
                app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, group.slot, equip);
                rapidEquipmentRequested = true;
                started = now;
                return true;
            }
            if (equip.reason != null) throw new AssertionError(group.name + ": " + equip.reason);
            if (equip.done && equipped(group.slot, id)) {
                rapidEquipmentIndex++;
                rapidEquipmentRequested = false;
                started = now;
                return true;
            }
            if (now - started > 3_000_000_000L)
                throw new AssertionError("Native equipment slot " + group.slot + " did not accept " + group.item
                        + " (have " + equippedId(group.slot) + ")");
            return true;
        }
        if (stage == 60) {
            if (rapidSpriteIndex == RAPID_SPRITES.size()) {
                System.out.println("CHECK: rapid battle-sprite skill sweep applied and animated");
                flags(view, 0);
                rapidSpriteRequested = rapidSpritePressed = false;
                rapidBumpReached = rapidBumpHeld = rapidBumpBackedOff = false;
                // Require a fresh bump for the final check even if an earlier action grazed it.
                sawShieldBump = false;
                started = now;
                stage = 61;
                return true;
            }
            var group = RAPID_SPRITES.get(rapidSpriteIndex);
            int id = 0;
            for (var sprite : app.Dp().sprites) if (sprite.PF().getName().equals(group.item)) id = sprite.vP();
            if (id == 0) throw new AssertionError("Missing seeded sprite " + group.item);
            if (!rapidSpriteRequested) {
                equip = new Confirm();
                app.Hb().bY(com.threerings.projectx.sprites.a.a.class).o(id, equip);
                rapidSpriteRequested = true;
                started = now;
                return true;
            }
            if (equip.reason != null) throw new AssertionError(group.name + ": " + equip.reason);
            if (!equip.done || app.Dp().equippedSprite != id) {
                if (now - started > 3_000_000_000L)
                    throw new AssertionError("Native sprite equip did not converge to " + group.item);
                return true;
            }
            var pet = authoritative.values().stream()
                    .filter(a -> a instanceof com.threerings.projectx.dungeon.data.actor.SpriteActor)
                    .findFirst()
                    .orElse(null);
            if (pet == null) {
                if (now - started > 5_000_000_000L)
                    throw new AssertionError("Equipped battle sprite has no native SpriteActor");
                return true;
            }
            if (!rapidSpritePressed && rapidSpriteIndex > 0) {
                // Later sprites share the member's skill recharge, so the rapid smoke only
                // proves each model equips and renders instead of paying another cooldown.
                var rendered = view.gk(pet.vP());
                if (rendered == null
                        || !rendered.acL().isVisible()
                        || rendered.acL().getConfig() == null) {
                    if (now - started > 5_000_000_000L)
                        throw new AssertionError("Equipped sprite never rendered: " + group.item);
                    return true;
                }
                capture("rapid-sprite-" + group.name);
                System.out.println("CHECK: rapid sprite " + group.name + " equipped and rendered");
                rapidSpriteIndex++;
                rapidSpriteRequested = false;
                started = now;
                return true;
            }
            if (!rapidSpritePressed) {
                int[] cooldown = (int[]) field(pet, "_nextSkill").get(pet);
                if (cooldown[0] > lastStamp) {
                    if (now - started > 6_000_000_000L)
                        throw new AssertionError("Battle sprite cooldown never became ready: " + group.name + " next="
                                + java.util.Arrays.toString(cooldown) + " stamp=" + lastStamp);
                    return true;
                }
                flags(view, group.flags);
                rapidSpritePressed = true;
                started = now;
                return true;
            }
            int elapsed = (int) ((now - started) / 1_000_000L);
            if (elapsed >= 120) flags(view, 0);
            int activity = InputBits.spriteSkill(group.flags);
            boolean applied = false;
            for (var actor : authoritative.values())
                if (actor instanceof com.threerings.projectx.dungeon.data.actor.SpriteActor p && p.amN() == activity) {
                    var sprite = view.gk(p.vP());
                    if (sprite != null && sprite.acL().isVisible() && activityPlaying(sprite, activity)) applied = true;
                }
            if (applied) {
                capture("rapid-sprite-" + group.name);
                System.out.println("CHECK: rapid sprite " + group.name + " activity=" + activity + " rendered");
                rapidSpriteIndex++;
                rapidSpriteRequested = rapidSpritePressed = false;
                flags(view, 0);
                started = now;
                return true;
            }
            if (now - started > 5_000_000_000L)
                throw new AssertionError("Sprite " + group.name + " never reached rendered activity " + activity);
            return true;
        }
        if (stage == 61) {
            var own = authoritative.get(app.Dp().pawnId);
            var cube = rapidCube();
            if (own == null || cube == null) {
                if (now - started > 5_000_000_000L)
                    throw new AssertionError("Rapid fixture cube disappeared before the shield bump");
                return true;
            }
            if (!rapidBumpReached) {
                float fromX = own.tQ().x, fromY = own.tQ().y;
                float dx = cube.tQ().x - own.tQ().x, dy = cube.tQ().y - own.tQ().y;
                float distance = (float) Math.hypot(dx, dy);
                if (!rapidBumpBackedOff) {
                    // The dodge action rolls the knight north toward the fixture cube, so back
                    // away until the approach again covers a real distance. The back-off stays
                    // north of the entrance ledge and its south exit drop.
                    if (distance < 3.5) {
                        moveToward(view, -dx, -dy, true);
                        if (now - started > 8_000_000_000L)
                            throw new AssertionError("Rapid smoke could not back away from the shield-bump cube");
                        return true;
                    }
                    moveToward(view, 0, 0, false);
                    rapidBumpBackedOff = true;
                    rapidBumpFromX = fromX;
                    rapidBumpFromY = fromY;
                    started = now;
                    return true;
                }
                if (distance > 1.15) {
                    moveToward(view, dx, dy, true);
                    if (now - started > 12_000_000_000L)
                        throw new AssertionError("Rapid smoke could not reach the shield-bump cube");
                    return true;
                }
                moveToward(view, 0, 0, false);
                if (Math.hypot(own.tQ().x - rapidBumpFromX, own.tQ().y - rapidBumpFromY) < 2)
                    throw new AssertionError("Native movement did not advance toward the rapid fixture cube");
                rapidBumpReached = true;
                started = now;
                capture("rapid-shield-bump-before");
                return true;
            }
            if (!rapidBumpHeld) {
                long shield = findItemId("Gear/Shield/Grey Owlite Shield");
                if (shield == 0) throw new AssertionError("Missing seeded Grey Owlite Shield");
                if (!equipped(2, shield)) {
                    equip = new Confirm();
                    app.Hb().bY(com.threerings.projectx.item.client.N.class).a(shield, 2, equip);
                    if (now - started > 3_000_000_000L)
                        throw new AssertionError("Native shield did not equip for the rapid bump");
                    return true;
                }
                flags(view, InputBits.DEFEND);
                rapidBumpHeld = true;
                started = now;
                return true;
            }
            if (sawShieldBump && rapidBumpFrames < 3 && now - started > 150_000_000L * rapidBumpFrames)
                capture("rapid-shield-bump-vfx-" + rapidBumpFrames++);
            if (sawShieldBump && (rapidBumpFrames >= 3 || now - started > 700_000_000L)) {
                flags(view, 0);
                System.out.println("CHECK: rapid smoke received the native shield bump VFX");
                stage = 62;
                started = now;
                return true;
            }
            if (now - started > 5_000_000_000L)
                throw new AssertionError("Rapid smoke did not receive a shield bump from the fixture cube");
            return true;
        }
        if (stage == 62) {
            flags(view, 0);
            if (!rapidFinalCaptured) {
                capture("rapid-final");
                rapidFinalCaptured = true;
            }
            finishImages();
            Files.writeString(output.resolve("primary-complete"), "");
            passed = done = true;
            System.out.println("PASS: stock client rapid combat sweep: direct scene jump, "
                    + RAPID_EQUIPMENT.size() + " armor/shield equips, " + RAPID_ACTIONS.size()
                    + " weapon/shield/sprite action cases with authoritative and rendered activities"
                    + " and projectiles, movement, and a native shield bump VFX");
            app.shutdown();
            return true;
        }
        return false;
    }

    private boolean equipped(int slot, long id) {
        return app.Dp().equipment != null
                && slot >= 0
                && slot < app.Dp().equipment.length
                && app.Dp().equipment[slot] == id;
    }

    private long equippedId(int slot) {
        return app.Dp().equipment != null && slot >= 0 && slot < app.Dp().equipment.length
                ? app.Dp().equipment[slot]
                : 0;
    }

    /** The relocated fixture cube is the only Training Cube close to the entrance. */
    private Actor rapidCube() {
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null) return null;
        return authoritative.values().stream()
                .filter(a -> a.getClass().getSimpleName().equals("Monster"))
                .filter(a -> a.PF().getName().equals("Character/NPC/Advanced Training Gym/Training Cube"))
                .filter(a -> a.tQ().y > own.tQ().y)
                .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                .orElse(null);
    }

    private boolean ownedProjectile(Actor actor, Action action) throws Exception {
        if ((int) field(actor, "_clientOid").get(actor) == app.Dp().yd()) return true;
        if (!actor.getClass().getSimpleName().equals("Bomb"))
            return (int) field(actor, "_faction").get(actor) == app.Dp().pawnId;
        String config = actor.PF().getName();
        return action.name.equals("tortofist-charge") && config.endsWith("Tortodrone Missile")
                || (action.name.equals("combuster-charge") || action.name.equals("amputator-charge"))
                        && config.equals("Bullet/Sword/Parts/Burst Trail");
    }

    private boolean sawShieldBump, sawVortexImplode, sawVortexExplode, sawVortexPull;
    private int bumpFrames, vortexFrames, vortexTarget;
    private float vortexDistance;

    private void vortexShieldTick(View view, long now) throws Exception {
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null || view.PO() == null) return;
        if (stage == 2) {
            if (!(own instanceof Dungeoneer)
                    || authoritative.size() < 200
                    || (app.Hf().mS() || app.GU())
                    || !view.PO().acL().isVisible()) return;
            if (trainingSince == 0) trainingSince = now;
            if (now - trainingSince < 3_000_000_000L) return;
            long id = findItemId("Gear/Shield/Grey Owlite Shield");
            if (id == 0) return;
            equip = new Confirm();
            app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, 2, equip);
            started = now;
            stage = 70;
            return;
        }
        if (stage == 70) {
            if (!equip.done) return;
            if (equip.reason != null) throw new AssertionError(equip.reason);
            if (now - started < 700_000_000L) return;
            capture("shield-bump-before");
            flags(view, InputBits.DEFEND);
            started = now;
            stage = 71;
            return;
        }
        if (stage == 71) {
            if (sawShieldBump && bumpFrames < 3 && now - started > 150_000_000L * bumpFrames) {
                capture("shield-bump-vfx-" + bumpFrames++);
            }
            if (now - started < 800_000_000L) return;
            flags(view, 0);
            if (!sawShieldBump) throw new AssertionError("Controlling client did not receive shield bump VFX");
            equip = new Confirm();
            app.Hb()
                    .bY(com.threerings.projectx.item.client.N.class)
                    .a(findItemId("Weapon/Bomb/Graviton Vortex"), 6, equip);
            started = now;
            stage = 72;
            return;
        }
        if (stage == 72) {
            if (!equip.done) return;
            if (equip.reason != null) throw new AssertionError(equip.reason);
            flags(view, 0);
            var weapon = (Item) field(view.PO().acU(), "_weapon").get(view.PO().acU());
            var renderedWeapon = (Item)
                    field(view.PO().implementation(), "_weapon").get(view.PO().implementation());
            if (now - started < 800_000_000L
                    || ((Dungeoneer) own).amN() != 0
                    || weapon == null
                    || renderedWeapon == null
                    || !weapon.c(app).getName().equals("Weapon/Bomb/Graviton Vortex")
                    || !renderedWeapon.c(app).getName().equals("Weapon/Bomb/Graviton Vortex")) return;
            var target = authoritative.values().stream()
                    .filter(a -> a.getClass().getSimpleName().equals("Monster")
                            && a.tQ().y > own.tQ().y + 1.7
                            && Math.abs(a.tQ().x - own.tQ().x) < .1)
                    .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                    .orElseThrow();
            vortexTarget = target.vP();
            vortexDistance = (float) Math.hypot(target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y);
            flags(view, InputBits.ACTION);
            started = now;
            stage = 73;
            return;
        }
        if (stage == 73) {
            long elapsed = now - started;
            if (elapsed >= 4_000_000_000L) flags(view, 0);
            for (var actor : authoritative.values())
                if (actor instanceof com.threerings.projectx.dungeon.data.actor.Bomb) {
                    String name = actor.PF().getName();
                    var sprite = view.gk(actor.vP());
                    // These invisible carriers render creation/destruction transients,
                    // rather than a persistent actor model. Review the captured pixels too.
                    if (sprite == null || !sprite.acU().PF().getName().equals(name)) continue;
                    if (name.equals("Bomb/Parts/Gravidos (Implode) (Charged)")) sawVortexImplode = true;
                    if (name.equals("Bomb/Parts/Gravidos (Explode) (Charged)")) sawVortexExplode = true;
                }
            var target = authoritative.get(vortexTarget);
            if (target != null
                    && Math.hypot(target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y) < vortexDistance - .5)
                sawVortexPull = true;
            if (elapsed > 5_500_000_000L + vortexFrames * 250_000_000L && vortexFrames < 16)
                capture("vortex-stage-" + vortexFrames++);
            if (elapsed < 10_000_000_000L) return;
            if (!sawVortexImplode || !sawVortexExplode || !sawVortexPull)
                throw new AssertionError("Missing rendered vortex stage or monster pull: " + sawVortexImplode + "/"
                        + sawVortexExplode + "/" + sawVortexPull);
            finishImages();
            passed = done = true;
            System.out.println(
                    "PASS: stock controlling client receives shield bump VFX; native vortex implode/explode stages initialize and pull a nearby cube");
            app.shutdown();
        }
    }

    private boolean blinkHidden, blinkVisible, arsenalOpened, arrivalFlag;
    private long arsenalPressed, arsenalOpenedAt;

    private void arsenalBlinkTick(View view, long now) throws Exception {
        var pawn = authoritative.get(app.Dp().pawnId);
        if (!(pawn instanceof Dungeoneer own)) return;
        if (arsenalStationOnly && stage == 46) {
            if (now - started < 1_500_000_000L) {
                moveToward(view, -1, 0, true);
                return;
            }
            flags(view, 0);
            if (arsenalStationState() == 0) {
                capture("native-arsenal-closed");
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: native Arsenal opens on interaction, retains its shared state while in range and closes after departure");
                app.shutdown();
                return;
            }
            if (now - started > 5_000_000_000L)
                throw new AssertionError("Arsenal remained open after leaving its range");
            return;
        }
        if (stage == 43) return;
        if (stage == 45) {
            if (own.bT(Dungeoneer.INVULNERABLE)) {
                blinkVisible |= view.PO().acL().isVisible();
                blinkHidden |= !view.PO().acL().isVisible();
            }
            if (blinkVisible && blinkHidden) {
                capture("training-command-entry-blink");
                app.Hf().bn(318);
                blinkHidden = blinkVisible = false;
                started = now;
                stage = 44;
            } else if (now - started > 5_000_000_000L)
                throw new AssertionError("/training did not arrive with visible entry blinking");
            return;
        }
        if (stage == 44) {
            if (view.sceneId() != 318) return;
            if (!blinkVisible || !blinkHidden) {
                if (own.bT(Dungeoneer.INVULNERABLE)) {
                    blinkVisible |= view.PO().acL().isVisible();
                    blinkHidden |= !view.PO().acL().isVisible();
                }
                if (now - started > 5_000_000_000L)
                    throw new AssertionError("Hall of Heroes entry did not visibly blink");
                return;
            }
            capture("hall-of-heroes-entry-blink");
            finishImages();
            passed = done = true;
            System.out.println(
                    "PASS: native Arsenal inventory, Training and Hall of Heroes entry blinking, and /training without a stale town confirmation");
            app.shutdown();
            return;
        }
        boolean protectedHit = own.bT(Dungeoneer.INVULNERABLE);
        if (stage == 2 && protectedHit) arrivalFlag = true;
        if (protectedHit) {
            boolean visible = view.PO().acL().isVisible();
            blinkHidden |= !visible;
            blinkVisible |= visible;
        }
        if (now - started > 25_000_000_000L)
            throw new AssertionError("Arsenal/blink timeout: prompt=" + own.OA() + " policy=" + app.Dp().equipPolicy
                    + " flags=" + own.bT(com.threerings.projectx.dungeon.data.actor.Dungeoneer.INVULNERABLE)
                    + " visible=" + blinkVisible + " hidden=" + blinkHidden + " position="
                    + own.tQ());
        if (stage == 2) {
            if (arsenalStationOnly && now - started < 1_000_000_000L)
                return; // Let the native entry HUD finish being added.
            if (arsenalStationOnly && arsenalStationState() != 0)
                throw new AssertionError("Arsenal opened before interaction");
            moveEast(view, false);
            if (own.QJ() instanceof com.threerings.tudey.data.EntityKey.Entry entry
                    && Integer.valueOf(1955).equals(entry.getKey())) {
                flags(view, InputBits.ACTION);
                arsenalPressed = now;
                stage = 42;
                return;
            }
            return;
        }
        if (now - arsenalPressed > 180_000_000L) flags(view, 0);
        Object hud = view.value().getClass().getMethod("JX").invoke(view.value());
        Object inventory = field(hud, "aEr").get(hud);
        if (inventory instanceof com.threerings.opengl.gui.aD window && window.isAdded()) {
            if (!arsenalOpened) {
                arsenalOpenedAt = now;
                arsenalOpened = true;
                System.out.println(
                        "CHECK: server interaction opened the native Arsenal window; policy=" + app.Dp().equipPolicy);
            }
            if (blinkVisible && blinkHidden && now - arsenalOpenedAt > 2_000_000_000L) {
                if (!arrivalFlag) throw new AssertionError("Training did not receive entry protection");
                if (app.getRoot().getDisplayWidth() < 1024)
                    throw new AssertionError("Native Arsenal viewport is too small for visual verification");
                // The stock Arsenal is now one combined inventory/equipment window (aEr);
                // aEt is the optional separate loadout panel, present only with saved loadouts.
                Object equipment = field(hud, "aEt").get(hud);
                if (equipment != null
                        && (!(equipment instanceof com.threerings.opengl.gui.aD equipmentWindow)
                                || !equipmentWindow.isAdded()))
                    throw new AssertionError("Native loadout window disappeared while open");
                capture("native-arsenal-open");
                capture("native-entry-blink");
                ((com.threerings.opengl.gui.aD) inventory).dismiss();
                if (equipment instanceof com.threerings.opengl.gui.aD equipmentWindow) equipmentWindow.dismiss();
                if (arsenalStationOnly) {
                    if (arsenalStationState() != 1)
                        throw new AssertionError("Arsenal did not retain its opening state while in range");
                    started = now;
                    stage = 46;
                    return;
                }
                app.Hc().a(null, "/haven", false);
                started = now;
                stage = 43;
            }
        }
    }

    private int arsenalStationState() throws Exception {
        for (var actor : authoritative.values())
            if (actor.PF().getName().startsWith("Dynamic/Misc/Arsenal/")
                    && actor instanceof com.threerings.projectx.dungeon.data.actor.Switch)
                return field(actor, "_state").getInt(actor);
        throw new AssertionError("Missing native Arsenal switch");
    }

    private boolean checkedStatuses,
            checkedEmergency,
            healthShieldEquipped,
            sawHurt,
            sawHealEffect,
            sawSparkEffect,
            healingWalk,
            checkedHealing;
    private Confirm sparkReply;
    private Confirm fullCapsuleReply;
    private long fullCapsuleId, fullCapsuleStarted, sparkVisualStarted, healthSceneReady;
    private boolean fullCapsuleAnimated, fullCapsuleChecked;

    private void healthTick(View view, long now) throws Exception {
        var party = (com.threerings.projectx.dungeon.data.PartyObject) app.Hq().Ds();
        Object hud = view.value().getClass().getMethod("JX").invoke(view.value());
        Object panel = field(hud, "aEH").get(hud);
        if (stage == 2) {
            if (healthSceneReady == 0) {
                healthSceneReady = now;
                return;
            }
            // Let the native scene-entry crossfade finish before inspecting the use animation.
            if (now - healthSceneReady < 3_000_000_000L) return;
            if (app.getRoot().getDisplayWidth() < 1024)
                throw new AssertionError("Health acceptance requires a visible native scene viewport");
            if (!fullCapsuleChecked) {
                if (fullCapsuleReply == null) {
                    for (var item : app.Dp().items)
                        if (item.acC() < 0 && item.c(app).getName().equals("Pickup/Capsule/Health Capsule"))
                            fullCapsuleId = item.acC();
                    if (fullCapsuleId == 0) {
                        if (now - started > 20_000_000_000L)
                            throw new AssertionError("Health Capsule fixture was not collected");
                        return;
                    }
                    fullCapsuleReply = new Confirm();
                    fullCapsuleStarted = now;
                    app.Hb()
                            .bY(com.threerings.projectx.item.client.N.class)
                            .a(fullCapsuleId, (Object) null, fullCapsuleReply);
                    return;
                }
                if (fullCapsuleReply.done && fullCapsuleReply.reason != null)
                    throw new AssertionError("Full-health capsule rejected: " + fullCapsuleReply.reason);
                var capsuleActor = authoritative.get(app.Dp().pawnId);
                if (capsuleActor instanceof Dungeoneer knight
                        && knight.amN() == 5
                        && !fullCapsuleAnimated
                        && now - fullCapsuleStarted >= 300_000_000L
                        && activityPlaying(view.PO(), 5)) {
                    capture("full-health-capsule-use");
                    fullCapsuleAnimated = true;
                }
                if (now - fullCapsuleStarted < 2_000_000_000L) return;
                boolean retained = false;
                for (var item : app.Dp().items)
                    if (item.acC() == fullCapsuleId && item.getCount() == 1) retained = true;
                var hp = party.health.iterator().next();
                if (!fullCapsuleReply.done
                        || !fullCapsuleAnimated
                        || !retained
                        || hp.current != hp.maximum
                        || sawHealEffect)
                    throw new AssertionError("Full-health capsule did not complete as animation-only use: confirmed="
                            + fullCapsuleReply.done + " animation=" + fullCapsuleAnimated + " retained=" + retained
                            + " hp=" + hp.current + "/" + hp.maximum + " healEffect=" + sawHealEffect);
                fullCapsuleChecked = true;
                System.out.println(
                        "CHECK: native full-health capsule animation, successful confirmation, unchanged inventory/HP and no healing effect");
            }
            if (!healthShieldEquipped) {
                if (equip == null) {
                    long id = 0;
                    for (var item : app.Dp().items)
                        if (item.c(app).getName().equals("Gear/Shield/Grey Owlite Shield")) id = item.acC();
                    if (id == 0) throw new AssertionError("Missing reported shield fixture");
                    equip = new Confirm();
                    app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, 2, equip);
                    return;
                }
                if (!equip.done) return;
                if (equip.reason != null) throw new AssertionError(equip.reason);
                healthShieldEquipped = true;
            }
            capture("health-before");
            party.speakService.a("Training chat remains connected", (byte) 0);
            Object bound = field(panel, "aFy").get(panel);
            System.out.println("HEALTH HUD: panel=" + panel.getClass().getName() + " bound=" + (bound == party)
                    + " party=" + party + " fields=" + field(panel, "aWZ").get(panel) + ","
                    + field(panel, "aXa").get(panel));
            if (bound != party) throw new AssertionError("Native health panel was not bound to the subscribed party");
            healthMaximum = party.health.iterator().next().maximum;
            trainingMap = SceneCatalog.load(Path.of("content/maps")).scene(294);
            var own = authoritative.get(app.Dp().pawnId);
            var hazard = authoritative.values().stream()
                    .filter(a -> a.getClass().getSimpleName().equals("Trap"))
                    .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                    .orElseThrow();
            hazardX = hazard.tQ().x;
            hazardY = hazard.tQ().y;
            konwayRoute = new ArrayList<>(routeTo(trainingMap, own.tQ().x, own.tQ().y, hazardX, hazardY));
            konwayRoute.add(new float[] {hazardX, hazardY});
            konwayRouteIndex = 0;
            started = now;
            stage = 40;
            return;
        }
        var own = authoritative.get(app.Dp().pawnId);
        var hp = party.health.iterator().next();
        if (now - started > 90_000_000_000L)
            throw new AssertionError("HUD damage timeout: hp=" + hp.current + "/" + hp.maximum + " hud="
                    + field(panel, "aWZ").get(panel) + "," + field(panel, "aXa").get(panel) + " actor=" + own.tQ());
        if (stage == 41) {
            if (sparkReply.done && sparkReply.reason != null) throw new AssertionError(sparkReply.reason);
            if (hp.current > 0 && sawSparkEffect) {
                if (sparkVisualStarted == 0) sparkVisualStarted = now;
                if (now - sparkVisualStarted < 300_000_000L) return;
                if (!sawHurt || !sawHealEffect) throw new AssertionError("Missing hurt or healing feedback");
                capture("spark-revived");
                finishImages();
                passed = done = true;
                System.out.println(
                        "PASS: original Fire/Shock traps with lowered Grey Owlite Shield, hurt animation, healing sound effect and paid Spark revive effect");
                app.shutdown();
            }
            return;
        }
        if (healingWalk && hp.current == healthMaximum) {
            checkedHealing = true;
            healingWalk = false;
            konwayRoute = new ArrayList<>(routeTo(trainingMap, own.tQ().x, own.tQ().y, hazardX, hazardY));
            konwayRoute.add(new float[] {hazardX, hazardY});
            konwayRouteIndex = 0;
        }
        if (konwayRouteIndex < konwayRoute.size()) {
            float[] point = konwayRoute.get(konwayRouteIndex);
            float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
            if (Math.hypot(dx, dy) < .25) {
                konwayRouteIndex++;
                moveToward(view, 0, 0, false);
            } else moveToward(view, dx, dy, true);
            return;
        }
        moveToward(view, 0, 0, false);
        if (hp.current > 0 && party.status.iterator().next().flags == 0) checkedEmergency = true;
        if (hp.current < healthMaximum) {
            int goal = field(panel, "aWZ").getInt(panel),
                    visible = field(panel, "aXa").getInt(panel);
            if (hp.current != goal)
                System.out.println(
                        "HEALTH DAMAGE: native=" + hp.current + "/" + hp.maximum + " hud=" + goal + "," + visible);
            if (goal != hp.current)
                throw new AssertionError("Native health HUD did not consume the party damage update");
            if (visible >= healthMaximum) return;
            if (field(own, "_hitTime").getInt(own) <= 0)
                throw new AssertionError("Player hit transient/sound timestamp missing");
            var status = party.status.iterator().next();
            if (status.conditions != null
                    && Arrays.stream(status.conditions)
                            .anyMatch(c -> c.getName().equals("Fire"))
                    && Arrays.stream(status.conditions)
                            .anyMatch(c -> c.getName().equals("Shock"))) {
                if (!checkedStatuses)
                    System.out.println(
                            "CHECK: native player Fire and Shock conditions, expiry and hit transient timestamp");
                checkedStatuses = true;
                if (!checkedHealing && !healingWalk) {
                    healingWalk = true;
                    konwayRoute = new ArrayList<>(routeTo(
                            trainingMap, own.tQ().x, own.tQ().y, trainingMap.spawnX(), trainingMap.spawnY() + 1));
                    konwayRoute.add(new float[] {trainingMap.spawnX(), trainingMap.spawnY() + 1});
                    konwayRouteIndex = 0;
                }
            }
            if (hp.current > 0 && status.flags == 0) checkedEmergency = true;
            if (hp.current == 0 && status.flags == 0) {
                if (!checkedStatuses || !checkedEmergency)
                    throw new AssertionError("Missing statuses or first emergency revive");
                boolean spark = false;
                for (Class<?> type = hud.getClass(); type != null; type = type.getSuperclass())
                    for (var f : type.getDeclaredFields()) {
                        f.setAccessible(true);
                        Object component = f.get(hud);
                        if (component instanceof com.threerings.projectx.dungeon.client.ai) spark = true;
                    }
                if (!spark) return;
                capture("spark-panel");
                sparkReply = new Confirm();
                party.partyService.a(app.Dp().knight, -1, sparkReply);
                stage = 41;
            }
        }
    }

    private Path mpRoot() {
        return peer ? output.getParent() : output;
    }

    private void mpMark(String name) throws Exception {
        Files.writeString(mpRoot().resolve(name), "");
    }

    private boolean mpHas(String name) {
        return Files.isRegularFile(mpRoot().resolve(name));
    }

    private void mpFinish(String message) throws Exception {
        capture("multiplayer-final");
        finishImages();
        passed = done = true;
        System.out.println("PASS: " + message);
        app.shutdown();
    }

    private void checkTrainingHud() throws Exception {
        var view = new View(app.GQ());
        Object hud = view.value().getClass().getMethod("JX").invoke(view.value());
        Object quickbarContainer = field(hud, "aEK").get(hud);
        Object panel = quickbarContainer == null
                ? null
                : field(quickbarContainer, "aVF").get(quickbarContainer);
        var party = app.Hq().Ds();
        if (!(party instanceof com.threerings.projectx.dungeon.data.LevelPartyObject level)
                || !level.hasPickups
                || !app.Hq().Ua()
                || !(panel instanceof com.threerings.projectx.dungeon.client.QuickbarPanel bar)
                || !bar.isVisible()
                || bar.getParent() == null)
            throw new AssertionError(
                    "Shared Training must attach the native item/sprite quickbar and revive-capable HUD");
        System.out.println("CHECK: shared Training quickbar is visible with native level HUD for " + app.Dp().knight);
    }

    private int mpTour;
    private Result mpBox;
    private Confirm mpUse;

    /** One real client forms a party in Haven, then enters Training with the party HUD populated. */
    private void partyHudTick(View view, long now) throws Exception {
        if (stage == 0) {
            if (started == 0) started = now;
            var raw = app.Hq().Ds();
            if (!(raw instanceof com.threerings.projectx.dungeon.data.PartyObject party) || party.partyService == null)
                return;
            for (int i = 1; i <= partyBots; i++)
                if (!Files.isRegularFile(output.resolve("guest-" + i + "/guest-ready"))) {
                    if (now - started > 240_000_000_000L)
                        throw new AssertionError("Headless party players never reached town");
                    return;
                }
            int expected = partyBots + 1;
            if (party.members.size() >= expected) {
                System.out.println(
                        "CHECK: " + party.members.size() + "-knight party formed in Haven; entering Training");
                started = now;
                stage = 1;
                app.Hf().bn(294);
                return;
            }
            if (now < partyNextInviteAt) return;
            for (int i = 1; i <= partyBots; i++) {
                String name = partyKnight(i);
                if (party.E(new com.threerings.util.Name(name)) != null) continue;
                long last = partyInvites.getOrDefault(name, 0L);
                if (now - last < 8_000_000_000L) continue;
                partyInvites.put(name, now);
                var confirm = new Confirm();
                party.partyService.l(new com.threerings.util.Name(name), confirm);
                System.out.println("CHECK: party HUD invites " + name + " (" + party.members.size() + " in party)");
                partyNextInviteAt = now + 1_200_000_000L;
                return;
            }
            return;
        }
        if (stage == 1) {
            if (view.sceneId() != 294 || !(view.PO().acU() instanceof Dungeoneer)) {
                if (now - started > 120_000_000_000L)
                    throw new AssertionError("Party HUD run did not reach the Training Hall; scene=" + view.sceneId());
                return;
            }
            var raw = app.Hq().Ds();
            if (!(raw instanceof com.threerings.projectx.dungeon.data.PartyObject party) || party.partyService == null)
                return;
            int expected = partyBots + 1;
            if (party.members.size() < expected) {
                if (now - started > 60_000_000_000L)
                    throw new AssertionError(
                            "Training party HUD lost members: " + party.members.size() + "/" + expected);
                return;
            }
            if (!partyHudPassed) {
                // The view reports the new interior before it has drawn a frame of it, so a
                // capture taken on arrival still shows the town. Wait for the interior.
                if (partyHudCaptureAt == 0) {
                    partyHudCaptureAt = now + 10_000_000_000L;
                    return;
                }
                if (now < partyHudCaptureAt) return;
                partyHudPassed = true;
                capture("party-hud");
                System.out.println("CHECK: real client party HUD in Training has " + party.members.size()
                        + " members (expected " + expected + ")");
                started = now;
            }
            // Keep the window up so the owner can watch the populated HUD.
            if (now - started > 600_000_000_000L) {
                finishImages();
                passed = done = true;
                System.out.println("PASS: the real client lists a " + expected
                        + "-knight party in the Training Hall HUD, one row per member");
                app.shutdown();
            }
        }
    }

    /**
     * Party admission cap and the mission-with-a-party answer, both driven by the real client: the
     * leader invites one headless knight per call until the fixture's party is full, a further
     * invitation must hit that cap, and a start of the working mission must come back with the
     * solo-party refusal instead of an internal gate error.
     */
    private void partyMissionTick(View view, long now) throws Exception {
        var raw = app.Hq().Ds();
        var party =
                raw instanceof com.threerings.projectx.dungeon.data.PartyObject object && object.partyService != null
                        ? object
                        : null;
        if (stage == 0) {
            if (started == 0) started = now;
            if (party == null) return;
            for (int i = 1; i <= partyBots; i++)
                if (!Files.isRegularFile(output.resolve("guest-" + i + "/guest-ready"))) {
                    if (now - started > 240_000_000_000L)
                        throw new AssertionError("Headless party players never reached town");
                    return;
                }
            int expected = partyBots + 1;
            if (party.members.size() >= expected) {
                capture("party-full-haven");
                System.out.println("CHECK: " + party.members.size()
                        + "-knight party formed in Haven; the stock client draws them");
                started = now;
                stage = 1;
                return;
            }
            if (now < partyNextInviteAt) return;
            for (int i = 1; i <= partyBots; i++) {
                String name = partyKnight(i);
                if (party.E(new com.threerings.util.Name(name)) != null) continue;
                long last = partyInvites.getOrDefault(name, 0L);
                if (now - last < 8_000_000_000L) continue;
                partyInvites.put(name, now);
                party.partyService.l(new com.threerings.util.Name(name), new Confirm());
                System.out.println("CHECK: party invites " + name + " (" + party.members.size() + " in party)");
                partyNextInviteAt = now + 1_200_000_000L;
                return;
            }
            return;
        }
        if (stage == 1) {
            if (party == null) return;
            if (partyCapConfirm == null) {
                partyCapConfirm = new Confirm();
                party.partyService.l(new com.threerings.util.Name(partyKnight(partyBots + 1)), partyCapConfirm);
                started = now;
                return;
            }
            if (!partyCapConfirm.done) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("An invitation beyond the party cap got no answer");
                return;
            }
            // The stock client prefixes an unanswered message key with "~"; the server's refusal
            // text arrives verbatim after it.
            if (partyCapConfirm.reason == null
                    || !partyCapConfirm.reason.replace("~", "").trim().equals("The party is full"))
                throw new AssertionError("The party cap did not refuse the next invitation: " + partyCapConfirm.reason);
            System.out.println("CHECK: an invitation beyond the " + (partyBots + 1)
                    + "-knight party is refused with \"The party is full\"");
            started = now;
            stage = 2;
            return;
        }
        if (!partyMissionStarted) {
            partyMissionConfirm = new Confirm();
            ((com.threerings.projectx.mission.client.r) app.Hb().bY(com.threerings.projectx.mission.client.r.class))
                    .a(
                            "shadow_beast",
                            com.threerings.projectx.dungeon.data.DungeonCodes.Difficulty.MEDIUM,
                            true,
                            partyMissionPrivate,
                            partyMissionPrivate,
                            partyMissionConfirm);
            partyMissionStarted = true;
            started = now;
            System.out.println((partyMissionPrivate ? "CHECK: private" : "CHECK: solo")
                    + " mission start requested with " + (partyBots + 1) + " knights in the party");
            return;
        }
        if (!partyMissionConfirm.done) {
            if (now - started > 20_000_000_000L) throw new AssertionError("A mission start with a party got no answer");
            return;
        }
        if (!partyMissionPrivate) {
            if (partyMissionConfirm.reason == null)
                throw new AssertionError("A solo start with a multi-knight party was accepted");
            if (!partyMissionConfirm.reason.contains("solo party"))
                throw new AssertionError("Unexpected solo party refusal: " + partyMissionConfirm.reason);
            capture("party-mission-solo-refused");
            System.out.println("CHECK: a solo start answered \"" + partyMissionConfirm.reason + "\"");
            partyMissionPrivate = true;
            partyMissionStarted = false;
            return;
        }
        if (partyMissionConfirm.reason != null)
            throw new AssertionError("A private party start was refused: " + partyMissionConfirm.reason);
        if (view == null) return;
        if (view.sceneId() != 351) {
            if (now - started > 30_000_000_000L)
                throw new AssertionError("The shared party lobby did not load; current scene=" + view.sceneId());
            return;
        }
        // The scene object arrives before the stock client finishes loading the lobby; capture the
        // rendered lobby instead of the loading gear, and fail if the client dies while loading.
        if (app.Hf().mS()
                || app.GU()
                || !Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())
                || view.PO() == null) {
            if (now - started > 30_000_000_000L)
                throw new AssertionError("The shared party lobby never finished rendering; scene=" + view.sceneId()
                        + " loading=" + (app.Hf().mS() || app.GU()));
            return;
        }
        if (partyLobbyRenderedAt == 0) {
            partyLobbyRenderedAt = now;
            return;
        }
        if (now - partyLobbyRenderedAt < 1_500_000_000L) return;
        var shared = app.Hq().Ds();
        if (!(shared instanceof com.threerings.projectx.dungeon.data.MissionPartyObject mission))
            throw new AssertionError("The shared party scene did not serve MissionPartyObject: "
                    + (shared == null ? "null" : shared.getClass().getName()));
        if (!"shadow_beast".equals(mission.missionId))
            throw new AssertionError("Shared party mission id mismatch: " + mission.missionId);
        capture("party-mission-shared-lobby");
        finishImages();
        passed = done = true;
        System.out.println(
                "PASS: " + (partyBots + 1) + "-knight party in the stock client, the next invitation refused, "
                        + "the solo start refused, and a private start reached the shared Shadow Beast lobby");
        app.shutdown();
    }

    /**
     * The real client opens a public Shadow Beast party alone, then fills its shared lobby with the
     * native invite action: the stock {@code MissionPartyObject} must report the lobby as open
     * ({@code memberLimit > 1}, {@code restricted} false), and {@code partyService.l} must add the
     * headless knight without sending the leader back to town.
     */
    private void partyLobbyInviteTick(View view, long now) throws Exception {
        if (stage == 0) {
            partyMissionConfirm = new Confirm();
            ((com.threerings.projectx.mission.client.r) app.Hb().bY(com.threerings.projectx.mission.client.r.class))
                    .a(
                            "shadow_beast",
                            com.threerings.projectx.dungeon.data.DungeonCodes.Difficulty.MEDIUM,
                            false,
                            false,
                            false,
                            partyMissionConfirm);
            started = now;
            stage = 1;
            System.out.println("CHECK: public mission start requested with no other party member");
            return;
        }
        if (stage == 1) {
            if (!partyMissionConfirm.done) {
                if (now - started > 20_000_000_000L) throw new AssertionError("A public mission start got no answer");
                return;
            }
            if (partyMissionConfirm.reason != null)
                throw new AssertionError("A public party start was refused: " + partyMissionConfirm.reason);
            started = now;
            stage = 2;
            return;
        }
        if (stage == 2) {
            if (view == null) return;
            if (view.sceneId() != 351) {
                if (now - started > 30_000_000_000L)
                    throw new AssertionError("The public party lobby did not load; current scene=" + view.sceneId());
                return;
            }
            if (app.Hf().mS()
                    || app.GU()
                    || !Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ())
                    || view.PO() == null) {
                if (now - started > 30_000_000_000L)
                    throw new AssertionError("The public party lobby never finished rendering; scene=" + view.sceneId()
                            + " loading=" + (app.Hf().mS() || app.GU()));
                return;
            }
            if (partyLobbyRenderedAt == 0) {
                partyLobbyRenderedAt = now;
                return;
            }
            if (now - partyLobbyRenderedAt < 1_500_000_000L) return;
            var shared = app.Hq().Ds();
            if (!(shared instanceof com.threerings.projectx.dungeon.data.MissionPartyObject mission)
                    || mission.partyService == null)
                throw new AssertionError("The public lobby did not serve MissionPartyObject: "
                        + (shared == null ? "null" : shared.getClass().getName()));
            if (!"shadow_beast".equals(mission.missionId)
                    || mission.memberLimit <= 1
                    || mission.restricted
                    || mission.inviteOnly
                    || !mission.allowFriends
                    || !mission.allowGuild
                    || !mission.SH()
                    || !mission.cj(false))
                throw new AssertionError("The public lobby does not report open party controls: limit="
                        + mission.memberLimit + " restricted=" + mission.restricted + " inviteOnly="
                        + mission.inviteOnly + " friends=" + mission.allowFriends + " guild=" + mission.allowGuild
                        + " members=" + mission.members.size());
            capture("party-lobby-open");
            System.out.println("CHECK: the stock client reports the public lobby as an open party (limit="
                    + mission.memberLimit + ", " + mission.Wp() + ")");
            partyMissionConfirm = new Confirm();
            mission.partyService.l(new com.threerings.util.Name(partyKnight(1)), partyMissionConfirm);
            started = now;
            stage = 3;
            return;
        }
        if (stage == 3) {
            if (!partyMissionConfirm.done) {
                if (now - started > 20_000_000_000L) throw new AssertionError("A lobby invitation got no answer");
                return;
            }
            if (partyMissionConfirm.reason != null)
                throw new AssertionError("A lobby invitation was refused: " + partyMissionConfirm.reason);
            started = now;
            stage = 4;
            return;
        }
        // The invitation was accepted; the invited knight must join this party without a move out.
        var shared = app.Hq().Ds();
        if (!(shared instanceof com.threerings.projectx.dungeon.data.MissionPartyObject mission)
                || mission.partyService == null) {
            if (now - started > 20_000_000_000L) throw new AssertionError("The lobby party object disappeared");
            return;
        }
        if (mission.members.size() < 2 || mission.E(new com.threerings.util.Name(partyKnight(1))) == null) {
            if (now - started > 30_000_000_000L)
                throw new AssertionError(
                        "The invited knight never joined the lobby party: " + mission.members.size() + " members");
            return;
        }
        if (view == null || view.sceneId() != 351) {
            if (now - started > 30_000_000_000L)
                throw new AssertionError("The lobby invitation moved the leader out of the lobby; scene="
                        + (view == null ? "null" : view.sceneId()));
            return;
        }
        // The party object updates before the HUD redraws it; capture the drawn lobby instead.
        if (partyLobbyInvitedAt == 0) {
            partyLobbyInvitedAt = now;
            return;
        }
        if (now - partyLobbyInvitedAt < 2_000_000_000L) return;
        capture("party-lobby-invited");
        finishImages();
        passed = done = true;
        System.out.println(
                "PASS: the stock client opened a public Shadow Beast lobby and filled it with a native invitation");
        app.shutdown();
    }

    private void multiplayerTick(View view, long now) throws Exception {
        // PO is the stock active/controlled sprite. It must remain the authenticated pawn.
        if (view.PO().acU().vP() != app.Dp().pawnId) {
            Object controller = view.acn();
            var scene = (com.threerings.tudey.data.TudeySceneObject)
                    field(controller, "cbs").get(controller);
            throw new AssertionError("Camera owns another pawn: expected " + app.Dp().pawnId + " got "
                    + view.PO().acU().vP() + " scene " + view.sceneId() + " client="
                    + app.Dp().yd() + " mapped=" + scene.id(app.Dp().yd()) + " controlled="
                    + field(controller, "chc").getInt(controller) + " target="
                    + field(controller, "chb").getInt(controller) + " occupants=" + scene.occupantInfo);
        }
        if (!authoritative.containsKey(app.Dp().pawnId)) return;
        var remote = authoritative.values().stream()
                .filter(a -> a.vP() != app.Dp().pawnId && a instanceof com.threerings.projectx.data.actor.Knight)
                .map(com.threerings.projectx.data.actor.Knight.class::cast)
                .findFirst()
                .orElse(null);
        if (peer) {
            if (!Files.exists(output.resolve("peer-ready"))) {
                capture("multiplayer-haven");
                Files.writeString(output.resolve("peer-ready"), "");
            }
            if (mpHas("mp-disconnected")) {
                if (stage == 0) {
                    app.Hf().bn(294);
                    stage = 90;
                    return;
                }
                if (stage == 90 && view.sceneId() == 294 && remote != null) {
                    mpMark("mp-reconnected");
                    stage = 91;
                }
                if (stage == 91 && mpHas("mp-complete"))
                    mpFinish("reconnected stock peer shares Training with correct camera and no duplicate knights");
                return;
            }
            if (stage == 0 && mpHas("mp-a-travel")) {
                app.Hf().bn(2);
                stage = 1;
                mpTour = 0;
                return;
            }
            if (stage == 1 && view.sceneId() == (mpTour % 2 == 0 ? 2 : 1)) {
                if (++mpTour == 4) {
                    mpMark("mp-b-travel");
                    stage = 2;
                } else app.Hf().bn(mpTour % 2 == 0 ? 2 : 1);
                return;
            }
            if (stage == 2 && remote != null && remote.amN() == 265) {
                System.out.println("CHECK: remote box activity " + remote.amN() + " rendered="
                        + (view.gk(remote.vP()) == null
                                ? "missing"
                                : ((com.threerings.projectx.data.actor.Knight)
                                                view.gk(remote.vP()).acU())
                                        .amN()));
                var sprite = view.gk(remote.vP());
                if (sprite != null && activityPlaying(sprite, 265)) {
                    var data = (List<?>) field(remote, "_activityData").get(remote);
                    if (data.size() < 2 || data.get(0).equals(data.get(1)))
                        throw new AssertionError("Peer reveal substituted the box for its actual reward");
                    capture("multiplayer-remote-box");
                    mpMark("mp-box-seen");
                    stage = 3;
                }
            }
            if (stage == 3 && mpHas("mp-confetti-go")) {
                mpUse = new Confirm();
                app.Hb()
                        .bY(com.threerings.projectx.item.client.N.class)
                        .a(findItemId("Usable/Confetti"), (Object) null, mpUse);
                stage = 4;
            }
            if (stage == 4 && mpUse.done) {
                if (mpUse.reason != null) throw new AssertionError(mpUse.reason);
                if (mpHas("mp-training")) {
                    app.Hf().bn(294);
                    stage = 5;
                }
            }
            if (stage == 5 && view.sceneId() == 294 && remote != null) {
                checkTrainingHud();
                mpMark("mp-shared");
                capture("multiplayer-training");
                stage = 6;
            }
            if (stage == 6 && remote != null && remote.amN() >= KnightCombat.NORMAL) {
                var sprite = view.gk(remote.vP());
                if (sprite != null && activityPlaying(sprite, remote.amN())) {
                    capture("multiplayer-remote-combat");
                    mpMark("mp-combat-seen");
                    stage = 7;
                }
            }
            if (stage == 7 && mpHas("mp-disconnect-go")) {
                mpMark("mp-disconnected");
                mpFinish(
                        "stock peer retains its camera during travel and renders remote Prize Box and combat; Confetti use confirmed");
            }
            return;
        }
        if (stage == 0 && remote != null) {
            capture("multiplayer-haven");
            app.Hf().bn(2);
            stage = 1;
            mpTour = 0;
            return;
        }
        if (stage == 1 && view.sceneId() == (mpTour % 2 == 0 ? 2 : 1)) {
            if (++mpTour == 4) {
                mpMark("mp-a-travel");
                stage = 2;
            } else app.Hf().bn(mpTour % 2 == 0 ? 2 : 1);
            return;
        }
        if (stage == 2 && mpHas("mp-b-travel") && remote != null) {
            mpBox = new Result();
            app.Hb()
                    .bY(com.threerings.projectx.item.client.N.class)
                    .b(findItemId("Upgrade/Prize Box/Surge Prize Box"), -1, mpBox);
            stage = 3;
            started = now;
        }
        if (stage == 3 && now - started > 25_000_000_000L && !mpHas("mp-box-seen"))
            throw new AssertionError("Remote box animation did not render");
        if (stage == 3 && mpBox.done) {
            if (mpBox.reason != null) throw new AssertionError(mpBox.reason);
            if (mpHas("mp-box-seen") && now - started > 9_000_000_000L) {
                mpMark("mp-confetti-go");
                stage = 4;
            }
        }
        if (stage == 4 && remote != null && remote.amN() == 267) {
            var sprite = view.gk(remote.vP());
            if (sprite != null && activityPlaying(sprite, 267)) {
                capture("multiplayer-remote-confetti");
                mpMark("mp-training");
                app.Hf().bn(294);
                stage = 5;
            }
        }
        if (stage == 5 && view.sceneId() == 294 && remote != null && mpHas("mp-shared")) {
            checkTrainingHud();
            if (authoritative.values().stream()
                            .filter(a -> a instanceof Dungeoneer)
                            .count()
                    != 2) throw new AssertionError("Shared Training has duplicate/missing players");
            // Native attack intent; the peer must render the resulting activity.
            GLFW.glfwFocusWindow(app.getWindow());
            flags(view, InputBits.ACTION);
            started = now;
            stage = 6;
        }
        if (stage == 6 && now - started > 250_000_000L) {
            flags(view, 0);
            if (mpHas("mp-combat-seen")) {
                mpMark("mp-disconnect-go");
                stage = 7;
            }
        }
        if (stage == 7 && mpHas("mp-disconnected") && remote == null) {
            mpMark("mp-survivor");
            capture("multiplayer-survivor");
            stage = 8;
        }
        if (stage == 8 && mpHas("mp-reconnected") && remote != null) {
            if (authoritative.values().stream()
                            .filter(a -> a instanceof Dungeoneer)
                            .count()
                    != 2) throw new AssertionError("Reconnect duplicated actors");
            mpMark("mp-complete");
            mpFinish(
                    "two stock clients: Haven, independent repeated travel/camera ownership, remote Prize Box/Confetti/combat, shared Training, disconnect survival and reconnect");
        }
    }

    private int sharedEnemy;
    private float sharedEnemyHealth;

    private float monsterHealth(Actor actor) throws Exception {
        return actor == null ? 0 : field(actor, "_healthPct").getFloat(actor);
    }
    /**
     * Derived replacement for the removed PartyObject.DamageEvent stream: the stock
     * client no longer receives discrete damage events. The Ironwood Giant's
     * retaliation is observed as the local party member losing health while the
     * Giant attacks nearby; the scripted knights' damage as the Giant losing health
     * while a helper attacks nearby.
     */
    private void observeTutorialDamage(int partyCurrent) throws Exception {
        if (partyCurrent >= 0) {
            if (tutorialPartyHealth >= 0
                    && partyCurrent < tutorialPartyHealth
                    && tutorialAttackingNear(tutorialBoss, app.Dp().pawnId)) {
                if (!tutorialGiantDamage)
                    System.out.println("GIANT DAMAGE: target=" + app.Dp().pawnId + " party health "
                            + tutorialPartyHealth + " -> " + partyCurrent);
                tutorialGiantDamage = true;
            }
            tutorialPartyHealth = partyCurrent;
        }
        if (authoritative.get(tutorialBoss) instanceof com.threerings.projectx.dungeon.data.actor.Monster boss) {
            float health = monsterHealth(boss);
            Float before = tutorialMonsterHealth.put(tutorialBoss, health);
            if (before != null && health < before - .001f)
                for (var actor : authoritative.values()) {
                    if (actor == boss || !(actor instanceof com.threerings.projectx.dungeon.data.actor.Monster monster))
                        continue;
                    if (monster.amN() < 4
                            || !actor.bT(com.threerings.projectx.dungeon.data.actor.Monster.TARGETED)
                            || !actor.PF()
                                    .getName()
                                    .startsWith("Character/Scripted/Missions/Tutorial/Crashsite/Mini Boss/Knights/"))
                        continue;
                    if (Math.hypot(actor.tQ().x - boss.tQ().x, actor.tQ().y - boss.tQ().y) > 4) continue;
                    String role =
                            actor.PF().getName().substring(actor.PF().getName().lastIndexOf('/') + 1);
                    if (tutorialHelperDamage.add(role))
                        System.out.println("HELPER DAMAGE: " + role + " -> Giant health " + before + " -> " + health);
                }
        }
    }

    private boolean tutorialAttackingNear(int attackerId, int targetId) {
        var attacker = authoritative.get(attackerId);
        var target = authoritative.get(targetId);
        if (!(attacker instanceof com.threerings.projectx.dungeon.data.actor.Monster monster) || target == null)
            return false;
        return monster.amN() >= 4 && Math.hypot(attacker.tQ().x - target.tQ().x, attacker.tQ().y - target.tQ().y) < 12;
    }
    /** A native training cube is placed in front of the disposable spawn by the parent fixture. */
    private void sharedWorldTick(View view, long now) throws Exception {
        if (view.PO().acU().vP() != app.Dp().pawnId) throw new AssertionError("Shared-world camera changed ownership");
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null) return;
        if (stage == 0) {
            if (peer) Files.writeString(output.resolve("peer-ready"), "");
            app.Hf().bn(294);
            stage = 1;
            started = now;
            return;
        }
        if (view.sceneId() != 294) return;
        if (stage == 1
                && authoritative.values().stream()
                                .filter(a -> a instanceof Dungeoneer)
                                .count()
                        == 2) {
            checkTrainingHud();
            mpUse = new Confirm();
            app.Hb().bY(com.threerings.projectx.item.client.N.class).a(findItemId(GUN), 6, mpUse);
            stage = 18;
            started = now;
        }
        if (stage == 18 && mpUse.done) {
            if (mpUse.reason != null) throw new AssertionError(mpUse.reason);
            var weapon = (Item) field(view.PO().acU(), "_weapon").get(view.PO().acU());
            if (weapon == null || !weapon.c(app).getName().equals(GUN)) return;
            var target = authoritative.values().stream()
                    .filter(a -> a.getClass().getSimpleName().equals("Monster") && monsterAlive(a))
                    .min(Comparator.comparingDouble(a -> Math.hypot(a.tQ().x - own.tQ().x, a.tQ().y - own.tQ().y)))
                    .orElseThrow();
            if (Math.hypot(target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y) > 4)
                throw new AssertionError("Missing nearby disposable target");
            sharedEnemy = target.vP();
            sharedEnemyHealth = monsterHealth(target);
            moveToward(view, target.tQ().x - own.tQ().x, target.tQ().y - own.tQ().y, false);
            mpMark(peer ? "world-shooter-b" : "world-shooter-a");
            stage = 2;
            started = now;
        }
        if (stage == 2 && mpHas("world-shooter-a") && mpHas("world-shooter-b")) {
            stage = peer ? 10 : 3;
            started = now;
        }
        if (stage == 3) {
            flags(view, (now - started) % 3_000_000_000L < 160_000_000L ? InputBits.ACTION : 0);
            if (monsterHealth(authoritative.get(sharedEnemy)) < sharedEnemyHealth) {
                flags(view, 0);
                sharedEnemyHealth = monsterHealth(authoritative.get(sharedEnemy));
                capture("shared-enemy-primary-hit");
                mpMark("world-hit-a");
                stage = 4;
                started = now;
            }
        }
        if (stage == 10 && mpHas("world-hit-a") && monsterHealth(authoritative.get(sharedEnemy)) < sharedEnemyHealth) {
            sharedEnemyHealth = monsterHealth(authoritative.get(sharedEnemy));
            capture("shared-enemy-observed-primary-hit");
            stage = 11;
            started = now;
        }
        if (stage == 11) {
            flags(view, (now - started) % 3_000_000_000L < 160_000_000L ? InputBits.ACTION : 0);
            if (monsterHealth(authoritative.get(sharedEnemy)) < sharedEnemyHealth) {
                flags(view, 0);
                capture("shared-enemy-peer-hit");
                mpMark("world-hit-b");
                stage = 12;
                started = now;
            }
        }
        if (stage == 4 && mpHas("world-hit-b") && monsterHealth(authoritative.get(sharedEnemy)) < sharedEnemyHealth) {
            capture("shared-enemy-observed-peer-hit");
            mpMark("world-complete");
            mpFinish(
                    "two stock players independently damage the same nearby Training enemy and both observe each other's damage");
        }
        if (stage == 12 && mpHas("world-complete"))
            mpFinish("stock peer independently damages the same Training enemy and observes the other player's hit");
        if (now - started > 60_000_000_000L)
            throw new AssertionError("Shared-world stage " + stage + " stalled at " + own.tQ());
    }

    private boolean monsterAlive(Actor actor) {
        try {
            return monsterHealth(actor) > 0;
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private void peerTick(View view) throws Exception {
        if (!Files.exists(output.resolve("peer-ready"))) {
            capture("town-peer");
            Files.writeString(output.resolve("peer-ready"), "");
        }
        for (var actor : authoritative.values())
            if (actor.vP() != app.Dp().pawnId && actor instanceof com.threerings.projectx.data.actor.Knight) {
                var sprite = view.gk(actor.vP());
                if (sprite == null || !sprite.acL().isVisible() || sprite.acL().getConfig() == null) continue;
                var position = sprite.acL().getLocalTransform().tU();
                if (Math.hypot(position.x - actor.tQ().x, position.y - actor.tQ().y) > 1) continue;
                if (!peerBaseline) {
                    peerStartX = actor.tQ().x;
                    peerStartY = actor.tQ().y;
                    peerRenderedX = position.x;
                    peerRenderedY = position.y;
                    peerBaseline = true;
                }
                if (!peerMotion
                        && Math.hypot(actor.tQ().x - peerStartX, actor.tQ().y - peerStartY) > 2
                        && Math.hypot(position.x - peerRenderedX, position.y - peerRenderedY) > 1.5) {
                    System.out.println("CHECK: peer model transform moved from " + peerRenderedX + "," + peerRenderedY
                            + " to " + position.x + "," + position.y);
                    capture("town-peer-movement");
                    peerMotion = true;
                    Files.writeString(output.resolve("peer-movement"), "");
                }
            }
        if (Files.isRegularFile(output.getParent().resolve("primary-complete"))) {
            if (!peerMotion) throw new AssertionError("Peer did not render the moving knight");
            finishImages();
            passed = done = true;
            System.out.println("PASS: graphical peer renders shared Town Square and the other knight's movement");
            app.shutdown();
        }
    }

    private int potId, hazardRound;
    private final Set<Integer> hazardIds = new HashSet<>();
    private boolean hazardRendered;
    private long hazardSince;

    private void hazardsTick(View view, long now) throws Exception {
        if (stage == 0) {
            if (arsenalBlinkOnly || healthOnly) {
                GLFW.glfwSetWindowSizeLimits(app.getWindow(), 1280, 800, GLFW.GLFW_DONT_CARE, GLFW.GLFW_DONT_CARE);
                GLFW.glfwSetWindowSize(app.getWindow(), 1280, 900);
                GLFW.glfwMaximizeWindow(app.getWindow());
            }
            if (arsenalBlinkOnly && !app.Hq().Uf())
                throw new AssertionError("Solo Town commands incorrectly require mission-abandonment confirmation");
            GLFW.glfwFocusWindow(app.getWindow());
            app.Hf().bn(294);
            stage = 70;
            started = now;
            return;
        }
        if (view.sceneId() != 294) return;
        var own = authoritative.get(app.Dp().pawnId);
        if (!(own instanceof Dungeoneer knight)) return;
        String potConfig = "Dynamic/Lift Objects/" + (hazardRound % 2 == 0 ? "Fire Pot" : "Oil Pot");
        String hazardConfig = "Bomb/Monster/" + (hazardRound % 2 == 0 ? "ScorcherTorch" : "Oil Slick");
        if (stage == 70) {
            var pot = authoritative.values().stream()
                    .filter(a -> a.PF().getName().equals(potConfig)
                            && !a.bT(com.threerings.projectx.data.actor.Lift.LIFTED)
                            && !a.bT(com.threerings.tudey.data.actor.Mobile.MOVING))
                    .findFirst()
                    .orElse(null);
            if (pot == null) {
                if (now - started > 15_000_000_000L) throw new AssertionError("Pot did not respawn: " + potConfig);
                return;
            }
            potId = pot.vP();
            float dx = pot.tQ().x - own.tQ().x, dy = pot.tQ().y - own.tQ().y;
            moveToward(view, dx, dy, Math.hypot(dx, dy) > 1.1);
            Object prompt = field(own, "_actionEntity").get(own);
            if (prompt instanceof com.threerings.tudey.data.EntityKey.Actor key && key.vP() == potId) {
                flags(view, InputBits.ACTION);
                stage = 71;
                started = now;
            }
            return;
        }
        if (stage == 71) {
            flags(view, 0);
            if (field(knight, "_lift").getInt(knight) == potId && now - started > 1_000_000_000L) {
                moveToward(view, 1, 0, false);
                flags(view, InputBits.ACTION);
                stage = 72;
                started = now;
            } else if (now - started > 8_000_000_000L) throw new AssertionError("Pot was not lifted");
            return;
        }
        if (stage == 72) {
            flags(view, 0);
            for (var actor : authoritative.values())
                if (actor.PF().getName().equals(hazardConfig)) {
                    if (!(actor instanceof com.threerings.projectx.dungeon.data.actor.Bomb))
                        throw new AssertionError("Hazard is not a native Bomb");
                    hazardIds.add(actor.vP());
                    var sprite = view.gk(actor.vP());
                    if (sprite != null
                            && sprite.acL().isVisible()
                            && sprite.acL().getConfig() != null) hazardRendered = true;
                }
            int expected = hazardRound % 2 == 0 ? 1 : 9;
            if (hazardIds.size() == expected && hazardRendered) {
                if (hazardSince == 0) hazardSince = now;
                if (now - hazardSince > 600_000_000L) {
                    capture("pot-" + hazardRound + "-" + hazardConfig.substring(13));
                    stage = 73;
                    started = now;
                }
            } else if (now - started > 8_000_000_000L)
                throw new AssertionError("Hazard did not render: " + hazardConfig + " count=" + hazardIds.size());
            return;
        }
        if (stage == 73) {
            if (hazardIds.stream().anyMatch(authoritative::containsKey)) {
                if (now - started > 17_000_000_000L) throw new AssertionError("Hazard was not removed");
                return;
            }
            if (!app.Hb().isLoggedOn()) throw new AssertionError("Client disconnected after pot throw");
            System.out.println("CHECK: " + potConfig + " native Bomb sprites rendered and expired, connection alive");
            hazardIds.clear();
            hazardRendered = false;
            hazardSince = 0;
            if (++hazardRound < 4) {
                stage = 70;
                started = now;
                return;
            }
            finishImages();
            passed = done = true;
            System.out.println(
                    "PASS: repeated native Fire/Oil Pot pickup, throw, Bomb hazard rendering, expiry and session survival");
            app.shutdown();
        }
    }

    private com.threerings.projectx.exchange.client.e depotWindow;
    private String depotItem;
    private int depotCount, depotQuantity, depotPrice, depotCrowns, depotEnergy, depotOfferId;
    private boolean depotUsesEnergy;
    private Confirm depotBuy, depotBilling;
    private Result depotInfo;
    private int townDialogCycles;
    private long townDialogMaximum;

    private void townDialogsTick(View view, long now) throws Exception {
        Object place = field(app.GQ(), "cbu").get(app.GQ());
        if (!(place instanceof com.threerings.projectx.town.data.TownSceneObject scene) || view.sceneId() != 1) return;
        if (stage == 0) {
            if (arsenalBlinkOnly) {
                GLFW.glfwSetWindowSizeLimits(app.getWindow(), 1280, 800, GLFW.GLFW_DONT_CARE, GLFW.GLFW_DONT_CARE);
                GLFW.glfwSetWindowSize(app.getWindow(), 1280, 900);
                GLFW.glfwMaximizeWindow(app.getWindow());
            }
            if (arsenalBlinkOnly && !app.Hq().Uf())
                throw new AssertionError("Solo Town commands incorrectly require mission-abandonment confirmation");
            GLFW.glfwFocusWindow(app.getWindow());
            started = now;
            stage = 80;
            return;
        }
        if (stage == 80) {
            if (now - started < 3_000_000_000L) return;
            equip = new Confirm();
            scene.townSceneService.o(equip);
            started = now;
            stage = 81;
            return;
        }
        if (stage == 81) {
            if (equip.reason != null) throw new AssertionError("Native crafter refused: " + equip.reason);
            if (!equip.done
                    || !(app.Dp().sceneDialog instanceof com.threerings.projectx.craft.data.CrafterDialogInfo)) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("Native crafter open queued for over 20 seconds");
                return;
            }
            long elapsed = now - started;
            townDialogMaximum = Math.max(townDialogMaximum, elapsed);
            System.out.printf(Locale.ROOT, "DIALOG: cycle=%d open=%.1fms%n", townDialogCycles, elapsed / 1e6);
            started = now;
            stage = 82;
            return;
        }
        if (stage == 82) {
            if (now - started < (townDialogCycles == 0 ? 600_000_000L : 100_000_000L)) return;
            if (townDialogCycles == 0) {
                boolean visible = false;
                for (int i = 0; i < app.getRoot().getWindowCount(); i++)
                    visible |= Class.forName("com.threerings.projectx.craft.a.o")
                            .isInstance(app.getRoot().getWindow(i));
                if (!visible) throw new AssertionError("Crafter data arrived without a native window");
                capture("haven-crafter-open");
            }
            scene.projectXSceneService.Q(app.Dp().sceneDialogCreated);
            started = now;
            stage = 83;
            return;
        }
        if (stage == 83) {
            if (app.Dp().sceneDialog != null) {
                if (now - started > 20_000_000_000L)
                    throw new AssertionError("Native crafter close queued for over 20 seconds");
                return;
            }
            long elapsed = now - started;
            townDialogMaximum = Math.max(townDialogMaximum, elapsed);
            System.out.printf(Locale.ROOT, "DIALOG: cycle=%d close=%.1fms%n", townDialogCycles, elapsed / 1e6);
            if (++townDialogCycles < 12) {
                equip = new Confirm();
                scene.townSceneService.o(equip);
                started = now;
                stage = 81;
                return;
            }
            started = now;
            stage = 84;
            return;
        }
        if (stage == 84 && now - started > 600_000_000L) {
            for (int i = 0; i < app.getRoot().getWindowCount(); i++)
                if (Class.forName("com.threerings.projectx.craft.a.o")
                        .isInstance(app.getRoot().getWindow(i)))
                    throw new AssertionError("Crafter window remained after native close");
            capture("haven-crafter-closed");
            finishImages();
            passed = done = true;
            System.out.printf(
                    Locale.ROOT,
                    "PASS: 12 rapid stock Haven crafter open/close cycles; maximum round trip %.1fms%n",
                    townDialogMaximum / 1e6);
            app.shutdown();
        }
    }

    private void depotTick(View view, long now) throws Exception {
        var own = authoritative.get(app.Dp().pawnId);
        if (own == null) return;
        if (stage == 0) {
            GLFW.glfwFocusWindow(app.getWindow());
            trainingMap = SceneCatalog.load(Path.of("content/maps")).scene(1);
            var entry = trainingMap.content().entries().stream()
                    .filter(e -> e.spec().text("config", "").equals("Shop/Haven/Spiral Quartermaster"))
                    .findFirst()
                    .orElseThrow();
            var npc = authoritative.values().stream()
                    .filter(a -> Math.hypot(a.tQ().x - entry.x(), a.tQ().y - entry.y()) < .1)
                    .findFirst()
                    .orElseThrow();
            konwayActor = npc.vP();
            konwayRoute = routeTo(trainingMap, own.tQ().x, own.tQ().y, npc.tQ().x, npc.tQ().y);
            konwayRouteIndex = 0;
            started = now;
            stage = 60;
            return;
        }
        if (stage == 60) {
            var npc = authoritative.get(konwayActor);
            if (konwayRouteIndex < konwayRoute.size()) {
                var point = konwayRoute.get(konwayRouteIndex);
                float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
                if (Math.hypot(dx, dy) < .30) {
                    konwayRouteIndex++;
                    moveToward(view, 0, 0, false);
                } else moveToward(view, dx, dy, true);
                return;
            }
            float dx = npc.tQ().x - own.tQ().x, dy = npc.tQ().y - own.tQ().y;
            Object prompt = field(own, "_actionEntity").get(own);
            if (prompt instanceof com.threerings.tudey.data.EntityKey.Actor key && key.vP() == konwayActor) {
                moveToward(view, dx, dy, false);
                flags(view, InputBits.ACTION);
                started = now;
                stage = 61;
                return;
            }
            moveToward(view, dx, dy, Math.hypot(dx, dy) > .82);
            return;
        }
        if (stage == 61) {
            flags(view, 0);
            for (int i = 0; i < app.getRoot().getWindowCount(); i++)
                if (app.getRoot().getWindow(i) instanceof com.threerings.projectx.exchange.client.e depot)
                    depotWindow = depot;
            if (depotWindow == null) {
                if (now - started > 10_000_000_000L)
                    throw new AssertionError("Supply Depot NPC did not construct its window");
                return;
            }
            if (!(app.Dp().sceneDialog instanceof com.threerings.projectx.exchange.data.DepotDialogInfo))
                throw new AssertionError("Missing native Depot dialog");
            @SuppressWarnings("unchecked")
            var offers = (Map<Integer, com.threerings.projectx.mission.data.RankGood>)
                    field(depotWindow, "bnI").get(depotWindow);
            if (offers == null || offers.isEmpty()) return;
            var entry = offers.entrySet().stream()
                    .filter(e -> e.getValue().special
                            && e.getValue().good instanceof com.threerings.projectx.shop.config.GoodConfig.Item
                            && ((com.threerings.projectx.shop.config.GoodConfig.Item) e.getValue().good)
                                    .item
                                    .getName()
                                    .equals("Ticket/Keys/Silver Key"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Featured Depot offers lost the native special flag"));
            var good = (com.threerings.projectx.shop.config.GoodConfig.Item) entry.getValue().good;
            int energy = (int) field(good, "_realEnergy").get(good),
                    crowns = (int) field(good, "_realPrice").get(good);
            if (!(boolean) field(good, "_sale").get(good)
                    || (int) field(good, "_originalPrice").get(good) != 750
                    || energy != 500) throw new AssertionError("Native discounted sale fields missing");
            depotUsesEnergy = energy > 0;
            depotPrice = depotUsesEnergy ? energy : crowns;
            depotItem = good.item.getName();
            depotQuantity = good.count;
            depotCount = itemCount(depotItem);
            depotCrowns = app.Dp().crowns;
            depotEnergy = app.Dp().energy;
            depotOfferId = entry.getKey();
            started = now;
            stage = 64;
            return;
        }
        if (stage == 64) {
            if (now - started < 1_000_000_000L) return;
            if (depotWindow.getGroup() != com.threerings.projectx.item.data.ItemCodes.Group.SPECIALS
                    || ((List<?>) field(depotWindow, "bnH").get(depotWindow)).isEmpty())
                throw new AssertionError("Kozma did not display populated Specials");
            capture("depot-npc-offers");
            depotBuy = new Confirm();
            ((com.threerings.projectx.mission.client.r) app.Hb().bY(com.threerings.projectx.mission.client.r.class))
                    .g(depotOfferId, depotPrice, depotBuy);
            started = now;
            stage = 62;
            return;
        }
        if (stage == 62) {
            if (depotBuy.reason != null) throw new AssertionError("In-game Depot purchase refused: " + depotBuy.reason);
            if (!depotBuy.done || now - started < 1_000_000_000L) return;
            if (itemCount(depotItem) != depotCount + depotQuantity
                    || app.Dp().crowns != depotCrowns - (depotUsesEnergy ? 0 : depotPrice)
                    || app.Dp().energy != depotEnergy - (depotUsesEnergy ? depotPrice : 0))
                throw new AssertionError("Native in-game purchase delivery/debit differs");
            capture("depot-in-game-purchase");
            depotWindow.fJ("purchase");
            depotInfo = new Result();
            depotBilling = new Confirm();
            var billing = (com.threerings.projectx.billing.a.a) app.Hb().bY(com.threerings.projectx.billing.a.a.class);
            billing.b("en", depotInfo);
            billing.c(0, "", depotBilling);
            started = now;
            stage = 63;
            return;
        }
        if (stage == 63) {
            if (!depotInfo.done || !depotBilling.done || now - started < 2_000_000_000L) return;
            if (depotInfo.reason == null || depotBilling.reason == null)
                throw new AssertionError("Unsupported billing operation reported success");
            if (!app.Hb().isLoggedOn() || itemCount(depotItem) != depotCount + depotQuantity)
                throw new AssertionError("Billing refusal altered session or inventory");
            capture("depot-disabled-purchase-tab");
            finishImages();
            passed = done = true;
            System.out.println(
                    "PASS: stock Supply Depot NPC opens, offers load, in-game purchase delivers/debits, purchase tab stays visible and billing requests fail safely");
            app.shutdown();
        }
    }

    private static final class Result implements com.threerings.presents.client.A.c {
        boolean done;
        String reason;
        Object value;

        public void bu(Object result) {
            value = result;
            done = true;
        }

        public void aT(String error) {
            reason = error;
            done = true;
        }
    }

    private void receive(SceneDeltaEvent event) {
        lastStamp = event.alG();
        if (itemsOnly && event.anf() != null)
            for (var effect : event.anf()) {
                String ref = effect.PF().toString();
                if (ref.contains("fx_fire.dat") || ref.contains("Player/Release Fireflies")) itemEffectSeen = true;
            }
        if ((vortexShieldOnly || rapidOnly) && event.anf() != null)
            for (var effect : event.anf())
                if (effect.PF().toString().contains("fx_shieldpush.dat")) {
                    try {
                        if (field(effect, "_clientOid").getInt(effect) != 0
                                || field(effect, "_target").get(effect) == null)
                            throw new AssertionError("Shield bump is predicted away or has no source actor target");
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                    sawShieldBump = true;
                }
        if (healthOnly && event.anf() != null)
            for (var effect : event.anf()) {
                String reference = effect.PF().toString();
                sawHealEffect |= reference.contains("heart_acquire_01.ogg");
                sawSparkEffect |= reference.contains("Player/Spark Rez");
            }
        // The first delta of a scene carries no previous reference (0); later ones name it.
        if (event.ana() == 0) authoritative.clear();
        if (event.anc() != null)
            for (var actor : event.anc()) {
                if (exploreTrace && actor.PF() != null && actor.PF().getName().matches(".*(Ironwood|Warning).*"))
                    System.out.printf(
                            java.util.Locale.ROOT,
                            "ACTOR-ADD %s at=%s%n",
                            actor.PF().getName(),
                            java.time.LocalTime.now().withNano(0));
                authoritative.put(actor.vP(), (Actor) actor.copy(null));
            }
        if (event.and() != null)
            for (var delta : event.and()) {
                Actor old = authoritative.get(delta.vP());
                if (old != null) authoritative.put(delta.vP(), (Actor) delta.apply(old));
            }
        if (event.ane() != null) for (int id : event.ane()) authoritative.remove(id);
        if (healthOnly && authoritative.get(app.Dp().pawnId) instanceof Dungeoneer own) sawHurt |= own.amN() == 274;
        if (stage == 6 && authoritative.get(app.Dp().pawnId) instanceof Dungeoneer own) {
            activities.add(own.amN());
            if (own.amN() == actions.get(index).required) requiredStarted = own.amO();
            if (movementOnly
                    && own.Xs() != null
                    && own.amN() == actions.get(index).required
                    && !own.bT(Dungeoneer.ATTACK_IMPULSE_APPLIED))
                throw new AssertionError("Authoritative lunge is missing its native impulse guard");
        }
    }

    /** Input layout is shared by client and server, so verify it against the client's own
     *  encoders and live command bindings instead of trusting the server's constants. */
    private static void verifyInputLayout(View view) throws Exception {
        for (int slot = 0; slot <= 7; slot++) {
            int encoded = com.threerings.projectx.dungeon.data.DungeonInputFrame.aJ(0, slot);
            if (encoded != InputBits.weaponSlot(slot)
                    || com.threerings.projectx.dungeon.data.DungeonInputFrame.fh(encoded) != slot)
                throw new AssertionError("Native weapon-slot encoding disagrees with InputBits for slot " + slot);
        }
        for (int skill = 0; skill <= 3; skill++) {
            int encoded = com.threerings.projectx.dungeon.data.DungeonInputFrame.aK(0, skill);
            if (encoded != (skill << InputBits.SPRITE_SKILL_SHIFT)
                    || com.threerings.projectx.dungeon.data.DungeonInputFrame.fi(encoded) != skill)
                throw new AssertionError("Native battle-sprite encoding disagrees with InputBits for skill " + skill);
        }
        Object controller = view.acn();
        Object bindings = field(controller, "chh").get(controller);
        Method get = bindings.getClass().getMethod("get", int.class);
        // Dungeon controllers register the four binding bits together in Ju(); town and
        // ready-room controllers register none, so only assert the set when it exists.
        if (bindingCount(get, bindings, com.threerings.projectx.client.Command.DEFEND) == 0) {
            System.out.println("CHECK: native input encoders match InputBits; no dungeon command bindings yet");
            return;
        }
        checkBinding(get, bindings, com.threerings.projectx.client.Command.DEFEND, "DEFEND", InputBits.DEFEND);
        checkBinding(get, bindings, com.threerings.projectx.client.Command.DODGE, "DODGE", InputBits.DODGE);
        checkBinding(
                get,
                bindings,
                com.threerings.projectx.client.Command.SHIELD_BASH,
                "SHIELD_BASH",
                InputBits.SHIELD_BASH);
        checkBinding(
                get,
                bindings,
                com.threerings.projectx.client.Command.AUTO_TARGET,
                "AUTO_TARGET",
                InputBits.AUTO_TARGET);
        System.out.println("CHECK: native input encoders and bindings match InputBits (slot "
                + InputBits.WEAPON_SLOT_MASK + ">>" + InputBits.WEAPON_SLOT_SHIFT + ", sprite "
                + InputBits.SPRITE_SKILL_MASK + ">>" + InputBits.SPRITE_SKILL_SHIFT + ", defend "
                + InputBits.DEFEND + ", dodge " + InputBits.DODGE + ", bash " + InputBits.SHIELD_BASH + ")");
    }

    /** Number of registered flag handlers for {@code command}'s bound keycodes. */
    private static int bindingCount(Method get, Object bindings, com.threerings.projectx.client.Command command)
            throws Exception {
        int seen = 0;
        for (Integer key : com.threerings.projectx.client.ProjectXPrefs.b(command)) {
            seen += registeredFlags(get, bindings, key);
        }
        return seen;
    }

    /** Every keycode bound to {@code command} must carry the native flag the table expects. */
    private static void checkBinding(
            Method get, Object bindings, com.threerings.projectx.client.Command command, String name, int expected)
            throws Exception {
        int seen = 0;
        for (Integer key : com.threerings.projectx.client.ProjectXPrefs.b(command)) {
            Object observers = get.invoke(bindings, key.intValue());
            if (observers == null) continue;
            for (Object observer : (List<?>) field(observers, "Kv").get(observers)) {
                Integer bit = bindingBit(observer);
                if (bit == null) continue;
                seen++;
                if (bit != expected)
                    throw new AssertionError(
                            name + " is bound to native flag " + bit + " but InputBits says " + expected);
            }
        }
        if (seen == 0) throw new AssertionError("The stock controller registered no " + name + " flag binding");
    }

    /** Flag handlers registered for one keycode; {@code D} keys by keycode, not command. */
    private static int registeredFlags(Method get, Object bindings, Integer key) throws Exception {
        Object observers = get.invoke(bindings, key.intValue());
        if (observers == null) return 0;
        int seen = 0;
        for (Object observer : (List<?>) field(observers, "Kv").get(observers))
            if (bindingBit(observer) != null) seen++;
        return seen;
    }

    /** {@code com.threerings.tudey.a.d} holds the flag bit; {@code c} wraps it per keycode. */
    private static Integer bindingBit(Object observer) throws Exception {
        String type = observer.getClass().getName();
        if (type.equals("com.threerings.tudey.a.d"))
            return field(observer, "chF").getInt(observer);
        if (!type.equals("com.threerings.tudey.a.c")) return null;
        Object wrapped = field(observer, "chC").get(observer);
        return wrapped == null ? null : bindingBit(wrapped);
    }

    private static void flags(View view, int flags) throws Exception {
        // Stimulate only this application's controller; its unchanged frame builder,
        // local prediction and network transport remain active. No global input. Values are
        // the retail bits from InputBits, checked against the client's own encoders above.
        field(view.acn(), "_flags").setInt(view.acn(), flags);
    }

    private static void moveNorth(View view, boolean moving) throws Exception {
        // Stock aO(float) derives keyboard heading from bOE[0]-bOE[1] (Y)
        // and bOE[3]-bOE[2] (X). Exercise the own controller's north axis,
        // away from the authored south portal, before repeated combat lunges.
        float[] axes = (float[]) field(view.acn(), "chj").get(view.acn());
        Arrays.fill(axes, 0);
        axes[0] = 1;
        face(view, axes);
        if (!moving) Arrays.fill(axes, 0);
        flags(view, moving ? InputBits.MOVING : 0);
    }

    private static void moveEast(View view, boolean moving) throws Exception {
        float[] axes = (float[]) field(view.acn(), "chj").get(view.acn());
        Arrays.fill(axes, 0);
        axes[3] = 1;
        face(view, axes);
        if (!moving) Arrays.fill(axes, 0);
        flags(view, moving ? InputBits.MOVING : 0);
    }

    private static void moveToward(View view, float dx, float dy, boolean moving) throws Exception {
        float[] axes = (float[]) field(view.acn(), "chj").get(view.acn());
        Arrays.fill(axes, 0);
        float length = (float) Math.hypot(dx, dy);
        if (length > 0) {
            dx /= length;
            dy /= length;
            if (dy > 0) axes[0] = dy;
            else axes[1] = -dy;
            if (dx > 0) axes[3] = dx;
            else axes[2] = -dx;
        }
        if (length > 0) face(view, axes);
        if (!moving) Arrays.fill(axes, 0);
        flags(view, moving ? InputBits.MOVING : 0);
    }

    private static final com.threerings.math.Vector3f FACE_POINT = new com.threerings.math.Vector3f();
    private static Method facePickRay;
    /** The stock controller aims with the cursor: each frame it derives the cursor's pick ray,
     * intersects the pawn's ground plane and streams the resulting bearing as the input
     * facing (build 20261110044614 carries no joystick-aim entry point). Place the cursor
     * exactly like a player aiming along the given direction by solving the camera's own
     * pick-ray map, and let the unchanged frame builder do the rest. */
    private static void face(View view, float[] axes) throws Exception {
        float dx = axes[3] - axes[2], dy = axes[0] - axes[1];
        double length = Math.hypot(dx, dy);
        if (length <= 0.5) return;
        dx /= length;
        dy /= length;
        try {
            Object controller = view.acn();
            Object util = field(controller, "cha").get(controller);
            Object root = util.getClass().getMethod("getRoot").invoke(util);
            Object compositor = util.getClass().getMethod("getCompositor").invoke(util);
            Object camera = compositor.getClass().getMethod("getCamera").invoke(compositor);
            if (facePickRay == null)
                facePickRay =
                        camera.getClass().getMethod("getPickRay", int.class, int.class, com.threerings.math.c.class);
            Object placeView = field(controller, "chb").get(controller);
            Object handler = placeView.getClass().getMethod("ali").invoke(placeView);
            var target = (com.threerings.math.Vector3f)
                    handler.getClass().getMethod("getTarget").invoke(handler);
            var plane = (com.threerings.math.Plane) field(controller, "chv").get(controller);
            var pick = (com.threerings.math.c) field(controller, "_pick").get(controller);
            float scale = (float) root.getClass().getMethod("getScale").invoke(root);
            int width = (int) root.getClass().getMethod("getDisplayWidth").invoke(root);
            int height = (int) root.getClass().getMethod("getDisplayHeight").invoke(root);
            if (target == null || scale <= 0 || width <= 0 || height <= 0) return;
            // Aim two world units along the direction; the bearing only depends on the direction.
            float aimX = target.x + dx * 2f, aimY = target.y + dy * 2f;
            // Near the screen center the pick map is affine: sample it with the client's own
            // ray-caster and solve for the cursor position that lands on the aim point.
            int mx = com.threerings.math.a.x(width / (2f * scale)), my = com.threerings.math.a.x(height / (2f * scale));
            if (!ground(facePickRay, camera, plane, pick, mx, my, scale)) return;
            float ox = FACE_POINT.x, oy = FACE_POINT.y;
            float ax = 0, ay = 0, bx = 0, by = 0;
            if (ground(facePickRay, camera, plane, pick, mx + 24, my, scale)) {
                ax = (FACE_POINT.x - ox) / 24f;
                ay = (FACE_POINT.y - oy) / 24f;
            }
            if (ground(facePickRay, camera, plane, pick, mx, my + 24, scale)) {
                bx = (FACE_POINT.x - ox) / 24f;
                by = (FACE_POINT.y - oy) / 24f;
            }
            float det = ax * by - ay * bx;
            if (Math.abs(det) < 1e-9f) return;
            float rx = aimX - ox, ry = aimY - oy;
            float ux = (by * rx - bx * ry) / det, uy = (-ay * rx + ax * ry) / det;
            int px = Math.max(0, Math.min(com.threerings.math.a.x(width / scale) - 1, Math.round(mx + ux)));
            int py = Math.max(0, Math.min(com.threerings.math.a.x(height / scale) - 1, Math.round(my + uy)));
            root.getClass().getMethod("setMousePosition", int.class, int.class).invoke(root, px, py);
        } catch (ReflectiveOperationException | RuntimeException aimFailure) {
            /* transient view transitions keep the last cursor */
        }
    }
    /** Ground-plane intersection of the client's pick ray for a candidate cursor position. */
    private static boolean ground(
            Method pickRay,
            Object camera,
            com.threerings.math.Plane plane,
            com.threerings.math.c pick,
            int mouseX,
            int mouseY,
            float scale)
            throws Exception {
        pickRay.invoke(
                camera,
                com.threerings.math.a.x(scale * (float) mouseX),
                com.threerings.math.a.x(scale * (float) mouseY),
                pick);
        return plane.getIntersection(pick, FACE_POINT);
    }

    /**
     * Walk from the arrival point into the scene's native exit portal. A completable floor
     * connects the authored arrival to an authored exit through imported collision, so this
     * drives the stock controller along a route the server's own collision map accepts, then
     * requires the portal to fire: the client ending up in the destination scene.
     */
    private void exploreExitTick(View view, com.threerings.tudey.data.actor.Actor own, long now) throws Exception {
        if (exploreExitDestination != 0) {
            moveToward(view, 0, 0, false);
            if (now - exploreExitAt > 30_000_000_000L)
                throw new AssertionError("exit portal " + exploreExitTrigger.id() + " in scene " + exploreScene
                        + " never sent the client to scene " + exploreExitDestination);
            return;
        }
        if (exploreExitTrigger == null) {
            var map = SceneCatalog.load(Path.of("content/maps")).scene(exploreScene);
            var triggers = new ArrayList<>(map.portals().triggers());
            if (triggers.isEmpty())
                throw new AssertionError("scene " + exploreScene + " exports no native exit portal");
            triggers.sort(java.util.Comparator.comparingDouble(
                    t -> Math.hypot((t.minX() + t.maxX()) / 2 - own.tQ().x, (t.minY() + t.maxY()) / 2 - own.tQ().y)));
            var unreachable = new ArrayList<String>();
            for (var trigger : triggers) {
                var route = routeToExit(map, own.tQ().x, own.tQ().y, trigger);
                if (route.isEmpty()) {
                    unreachable.add(trigger.id() + "->" + trigger.destination());
                    continue;
                }
                exploreExitTrigger = trigger;
                exploreExitRoute = route;
                exploreExitStep = 0;
                System.out.println("CHECK: exit portal " + trigger.id() + " to scene " + trigger.destination()
                        + " reachable in " + route.size() + " waypoints"
                        + (unreachable.isEmpty() ? "" : "; unreachable exits " + unreachable));
                return;
            }
            throw new AssertionError("No collision-walkable native route from the arrival point to any of the "
                    + triggers.size() + " exit portals in scene " + exploreScene + " " + unreachable);
        }
        var trigger = exploreExitTrigger;
        if (exploreExitStep < exploreExitRoute.size()) {
            var point = exploreExitRoute.get(exploreExitStep);
            float dx = point[0] - own.tQ().x, dy = point[1] - own.tQ().y;
            if (Math.hypot(dx, dy) < .30) {
                exploreExitStep++;
                moveToward(view, 0, 0, false);
            } else moveToward(view, dx, dy, true);
            return;
        }
        if (!trigger.intersects(own.tQ().x, own.tQ().y)) {
            if (exploreExitStep++ > 4_000)
                throw new AssertionError("exit portal " + trigger.id() + " never reached in scene " + exploreScene);
            float centerX = (trigger.minX() + trigger.maxX()) / 2, centerY = (trigger.minY() + trigger.maxY()) / 2;
            moveToward(view, centerX - own.tQ().x, centerY - own.tQ().y, true);
            return;
        }
        moveToward(view, 0, 0, false);
        exploreExitDestination = trigger.destination();
        exploreExitAt = now;
        capture("explore-" + exploreScene + "-in-exit-portal");
        System.out.println("CHECK: knight stands inside exit portal " + trigger.id()
                + "; waiting for the server to move it to scene " + trigger.destination());
    }

    /**
     * Same walkability search as {@link #routeTo}, but the goal portal's sensor is a legal
     * destination instead of an obstacle, and the route ends inside it.
     */
    private static List<float[]> routeToExit(
            org.tortodrone.core.world.MapScene map,
            float x,
            float y,
            org.tortodrone.core.world.ScenePortals.Trigger goal) {
        float goalX = (goal.minX() + goal.maxX()) / 2, goalY = (goal.minY() + goal.maxY()) / 2;
        var route = walkRoute(
                map,
                x,
                y,
                goalX,
                goalY,
                (px, py) -> goal.intersects(px, py) || Math.hypot(px - goalX, py - goalY) <= .5,
                goal);
        return route == null ? List.of() : route;
    }

    /** One collision route across the map's native walkable cells.
     *
     * <p>The search box comes from the two endpoints and is retried one margin wider: a fixed
     * cell bound truncated long floors, so a destination past it looked unreachable while the
     * unchanged client walks there without complaint.
     */
    private static List<float[]> walkRoute(
            org.tortodrone.core.world.MapScene map,
            float x,
            float y,
            float goalX,
            float goalY,
            java.util.function.BiPredicate<Float, Float> reached,
            org.tortodrone.core.world.ScenePortals.Trigger goal) {
        record Cell(int x, int y) {
            float wx() {
                return x * .25f;
            }

            float wy() {
                return y * .25f;
            }
        }
        Cell start = new Cell(Math.round(x * 4), Math.round(y * 4));
        if (!map.collision().walkable(start.wx(), start.wy())) {
            // A native arrival can leave the pawn a fraction outside the walkable floor, and a
            // search started in an unwalkable cell expands nowhere and reports no route.
            Cell nearest = null;
            double closest = Double.MAX_VALUE;
            for (int i = -40; i <= 40; i++)
                for (int j = -40; j <= 40; j++) {
                    var candidate = new Cell(start.x() + i, start.y() + j);
                    if (!map.collision().walkable(candidate.wx(), candidate.wy())) continue;
                    double distance = Math.hypot(candidate.wx() - x, candidate.wy() - y);
                    if (distance < closest) {
                        closest = distance;
                        nearest = candidate;
                    }
                }
            if (nearest != null) start = nearest;
        }
        Cell target = new Cell(Math.round(goalX * 4), Math.round(goalY * 4));
        int[][] directions = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        List<Cell> cells = null;
        for (int margin : new int[] {48, 192, 768}) {
            int minX = Math.min(start.x(), target.x()) - margin, maxX = Math.max(start.x(), target.x()) + margin;
            int minY = Math.min(start.y(), target.y()) - margin, maxY = Math.max(start.y(), target.y()) + margin;
            var previous = new HashMap<Cell, Cell>();
            var pending = new ArrayDeque<Cell>();
            previous.put(start, null);
            pending.add(start);
            Cell end = null;
            while (!pending.isEmpty()) {
                Cell here = pending.removeFirst();
                if (reached.test(here.wx(), here.wy())) {
                    end = here;
                    break;
                }
                for (var d : directions) {
                    Cell next = new Cell(here.x() + d[0], here.y() + d[1]);
                    float nx = next.wx(), ny = next.wy();
                    if (next.x() < minX
                            || next.x() > maxX
                            || next.y() < minY
                            || next.y() > maxY
                            || previous.containsKey(next)
                            || !map.collision().walkable(nx, ny)
                            || map.portals().triggers().stream().anyMatch(t -> !t.equals(goal) && t.intersects(nx, ny)))
                        continue;
                    previous.put(next, here);
                    pending.addLast(next);
                }
            }
            if (end == null) continue;
            cells = new ArrayList<>();
            for (Cell p = end; p != null; p = previous.get(p)) cells.add(p);
            Collections.reverse(cells);
            break;
        }
        if (cells == null) return null;
        var result = new ArrayList<float[]>();
        float px = x, py = y;
        for (int i = 1; i < cells.size(); ) {
            int far = i;
            for (int j = i; j < cells.size(); j++) {
                Cell candidate = cells.get(j);
                if (Math.hypot(candidate.wx() - px, candidate.wy() - py) > 1.25
                        || !map.collision().walkableSegment(px, py, candidate.wx(), candidate.wy())
                        || !clearOfOtherPortals(map, goal, px, py, candidate.wx(), candidate.wy())) break;
                far = j;
            }
            Cell point = cells.get(far);
            result.add(new float[] {point.wx(), point.wy()});
            px = point.wx();
            py = point.wy();
            i = far + 1;
        }
        return List.copyOf(result);
    }

    private static boolean clearOfOtherPortals(
            org.tortodrone.core.world.MapScene map,
            org.tortodrone.core.world.ScenePortals.Trigger goal,
            float ax,
            float ay,
            float bx,
            float by) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(bx - ax, by - ay) / .05));
        for (int i = 0; i <= steps; i++) {
            float f = (float) i / steps, x = ax + (bx - ax) * f, y = ay + (by - ay) * f;
            for (var t : map.portals().triggers()) if (!t.equals(goal) && t.intersects(x, y)) return false;
        }
        return true;
    }

    private static List<float[]> routeTo(
            org.tortodrone.core.world.MapScene map, float x, float y, float targetX, float targetY) {
        var route =
                walkRoute(map, x, y, targetX, targetY, (px, py) -> Math.hypot(px - targetX, py - targetY) <= 1.9, null);
        if (route == null)
            throw new AssertionError(
                    "No collision-walkable native route from " + x + "," + y + " to " + targetX + "," + targetY);
        return route;
    }

    /** Route into a prop's own native interaction region, which is not always its centre. */
    private static List<float[]> routeToInteraction(
            org.tortodrone.core.world.MapScene map, float x, float y, SceneContent.Entry entry) {
        var spec = entry.spec();
        var reached = (java.util.function.BiPredicate<Float, Float>)
                (px, py) -> spec.contains(entry.x(), entry.y(), entry.rotation(), px, py, .25f);
        var route = walkRoute(map, x, y, entry.x(), entry.y(), reached, null);
        if (route == null)
            throw new AssertionError("No collision-walkable native route from " + x + "," + y
                    + " into prop interaction " + entry.key() + " at " + entry.x() + "," + entry.y());
        return route;
    }

    private String konwayState(Actor own) {
        if (own == null) return " konway=own-missing";
        var npc = authoritative.get(konwayActor);
        if (npc == null) return " konway=npc-missing own=" + own.tQ();
        try {
            Object action = field(own, "_actionEntity").get(own),
                    description = field(own, "_actionDesc").get(own);
            Object controller = new View(app.GQ()).acn();
            String key = action instanceof com.threerings.tudey.data.EntityKey.Actor actor
                    ? Integer.toString(actor.vP())
                    : String.valueOf(action);
            String waypoint = konwayRouteIndex < konwayRoute.size()
                    ? Arrays.toString(konwayRoute.get(konwayRouteIndex))
                    : "complete";
            return " konwayPos=" + own.tQ() + " npc=" + npc.tQ() + " dist="
                    + Math.hypot(npc.tQ().x - own.tQ().x, npc.tQ().y - own.tQ().y)
                    + " facing=" + own.tR() + " actionEntity=" + key + " actionDesc=" + description + " controller="
                    + controller.getClass().getName()
                    + " route=" + konwayRouteIndex + "/" + konwayRoute.size() + " waypoint=" + waypoint;
        } catch (Exception error) {
            return " konway diagnostics failed=" + error;
        }
    }

    private Actor viewPawn() {
        return authoritative.get(app.Dp().pawnId);
    }

    private void loadNeedleHeadings() throws Exception {
        for (var attack :
                FireCatalog.load(Path.of("content/_internal/fires.json.gz")).entries())
            if (attack.weaponConfig().equals(NEEDLE)) {
                var headings = new ArrayList<Heading>();
                for (var fire : attack.fireRefs()) collectNeedleHeadings(fire.action(), headings);
                needleHeadings.put(attack.activity(), List.copyOf(headings));
            }
    }

    private static void collectNeedleHeadings(FireCatalog.Action action, List<Heading> headings) {
        if (action.kind() == FireCatalog.Kind.EMIT_PROJECTILE
                && action.actor().nativeType().equals("BULLET")) {
            if (!action.relative()) throw new AssertionError("Needle fire action lost its captured relative facing");
            headings.add(new Heading(action.rotation(), action.rotationVariance()));
        }
        for (var child : action.children()) collectNeedleHeadings(child, headings);
    }

    private boolean assignVialQuickbar(long now) throws Exception {
        vialItemId = findItemId(vialItemConfig);
        if (vialItemId == 0) return false;
        vialCountBefore = itemCount(vialItemConfig);
        if (vialItemId >= 0)
            throw new AssertionError("Training Vial pickup did not create a temporary native item id: " + vialItemId);
        if (app.Dp().quickbar == null || app.Dp().quickbar.length != 4)
            throw new AssertionError("Native quickbar is not a four-slot array");
        if (Arrays.stream(app.Dp().quickbar).noneMatch(id -> id == vialItemId)) {
            if (vialQuickbarAwaitSince == 0) vialQuickbarAwaitSince = now;
            if (now - vialQuickbarAwaitSince > 4_000_000_000L)
                throw new AssertionError("Collected Vial id " + vialItemId + " is absent from native quickbar "
                        + Arrays.toString(app.Dp().quickbar));
            return false;
        }
        vialQuickbarReply = new Confirm();
        app.Hb()
                .bY(com.threerings.projectx.item.client.N.class)
                .a(vialItemId, com.threerings.projectx.item.data.ItemCodes.Location.QUICKBAR, 3, vialQuickbarReply);
        started = now;
        stage = 29;
        return true;
    }

    private long findItemId(String config) {
        if (config == null) return 0;
        for (var item : app.Dp().items) if (item.c(app).getName().equals(config)) return item.acC();
        return 0;
    }

    private int itemCount(String config) {
        if (config == null) return 0;
        int count = 0;
        for (var item : app.Dp().items) if (item.c(app).getName().equals(config)) count += item.getCount();
        return count;
    }
    // The stock jar contains both a package and a class named tudey.a;
    // Java source cannot name its obfuscated view/sprite types directly.
    private record View(Object value) {
        Sprite PO() throws Exception {
            // Current build: UQ() is the controlled/own sprite; fall back to alw() (the
            // followed target, and the only synthetic sprite in the Ready Room).
            // 2026-12-22 renamed the old alz() sprite getter to alw() and gave alz() a new
            // camera meaning, so resolve by the current name rather than the old one.
            Object sprite = method(value, "UQ").invoke(value);
            if (sprite == null) sprite = method(value, "alw").invoke(value);
            return sprite == null ? null : new Sprite(sprite);
        }

        Sprite gk(int id) throws Exception {
            Object sprite = value.getClass().getMethod("hK", int.class).invoke(value, id);
            return sprite == null ? null : new Sprite(sprite);
        }

        int sceneId() throws Exception {
            var model = (com.threerings.tudey.data.TudeySceneModel)
                    value.getClass().getMethod("YT").invoke(value);
            return model == null ? 0 : model.sceneId;
        }

        Object acn() throws Exception {
            return value.getClass().getMethod("Kp").invoke(value);
        }

        com.threerings.opengl.scene.e scene() throws Exception {
            return (com.threerings.opengl.scene.e)
                    value.getClass().getMethod("alk").invoke(value);
        }
    }

    private record Sprite(Object value) {
        Actor acU() throws Exception {
            return (Actor) value.getClass().getMethod("alP").invoke(value);
        }

        com.threerings.opengl.model.h acL() throws Exception {
            return (com.threerings.opengl.model.h)
                    value.getClass().getMethod("Vi").invoke(value);
        }

        Object implementation() throws Exception {
            return value.getClass().getMethod("alO").invoke(value);
        }
    }

    private static Field uniqueField(Object target, Class<?> fieldType) throws Exception {
        Field found = null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass())
            for (Field candidate : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                        || !fieldType.isAssignableFrom(candidate.getType())) continue;
                if (found != null)
                    throw new IllegalStateException("Ambiguous native field of type " + fieldType.getName() + " on "
                            + target.getClass().getName());
                found = candidate;
            }
        if (found == null)
            throw new NoSuchFieldException(
                    fieldType.getName() + " on " + target.getClass().getName());
        found.setAccessible(true);
        return found;
    }

    /** Idle/equip poses that stay playing even when no action activity is running. */
    private static boolean idleAnimation(String name) {
        String base = name.contains("@") ? name.substring(0, name.indexOf('@')) : name;
        return base.equals("character/pc/hands_closed.dat")
                || base.equals("character/pc/draw_weapon.dat")
                || base.equals("character/pc/draw_shield.dat")
                || base.startsWith("character/pc/ready_");
    }

    private static boolean activityPlaying(Sprite sprite, int activity) throws Exception {
        Object impl = sprite.implementation();
        var registry = (com.samskivert.util.D<?>)
                uniqueField(impl, com.samskivert.util.D.class).get(impl);
        Object current = registry.get(activity);
        if (current == null) return false;
        var animations = (com.threerings.opengl.model.a[])
                uniqueField(current, com.threerings.opengl.model.a[].class).get(current);
        for (var animation : animations) if (animation != null && animation.isPlaying()) return true;
        return false;
    }

    private List<com.threerings.config.ConfigReference<?>> expectedTransients(Actor actor) throws Exception {
        var expected = new ArrayList<com.threerings.config.ConfigReference<?>>();
        if (actor.PF() == null) return expected;
        var manager = app.getConfigManager();
        var config = manager.a(com.threerings.tudey.config.ActorConfig.class, actor.PF());
        if (config == null) return expected;
        var original = config.ah(manager);
        var spriteConfig = original == null ? null : original.sprite;
        if (spriteConfig == null) return expected;
        var visited = new HashSet<String>();
        if (spriteConfig.creationTransient != null)
            collectModelTransients(manager, spriteConfig.creationTransient, expected, visited, 0);
        if (spriteConfig.destructionTransient != null)
            collectModelTransients(manager, spriteConfig.destructionTransient, expected, visited, 0);
        if (spriteConfig instanceof com.threerings.projectx.dungeon.config.DungeonActorSpriteConfig.Bullet bullet
                && bullet.fizzleTransient != null)
            collectModelTransients(manager, bullet.fizzleTransient, expected, visited, 0);
        return expected;
    }

    private static void collectModelTransients(
            com.threerings.config.ConfigManager manager,
            com.threerings.config.ConfigReference<?> reference,
            List<com.threerings.config.ConfigReference<?>> expected,
            Set<String> visited,
            int depth)
            throws Exception {
        if (reference == null || depth > 6) return;
        String key = reference.getName() + "|" + reference.lh();
        if (!visited.add(key)) return;
        expected.add(reference);
        Object resolved;
        try {
            resolved = manager.a(
                    com.threerings.opengl.model.config.ModelConfig.class,
                    (com.threerings.config.ConfigReference<com.threerings.opengl.model.config.ModelConfig>) reference);
        } catch (Throwable ignored) {
            return;
        }
        if (resolved == null) return;
        collectNestedModelTransients(
                manager,
                resolved,
                expected,
                visited,
                Collections.newSetFromMap(new IdentityHashMap<>()),
                depth + 1);
    }

    private static void collectNestedModelTransients(
            com.threerings.config.ConfigManager manager,
            Object object,
            List<com.threerings.config.ConfigReference<?>> expected,
            Set<String> visited,
            Set<Object> seen,
            int depth)
            throws Exception {
        if (object == null || depth > 6) return;
        if (object instanceof Collection<?> collection) {
            for (var item : collection)
                collectNestedModelTransients(manager, item, expected, visited, seen, depth + 1);
            return;
        }
        if (object instanceof Map<?, ?> map) {
            for (var item : map.values())
                collectNestedModelTransients(manager, item, expected, visited, seen, depth + 1);
            return;
        }
        if (object.getClass().isArray()) {
            if (object.getClass().getComponentType().isPrimitive()) return;
            for (int i = 0; i < java.lang.reflect.Array.getLength(object); i++)
                collectNestedModelTransients(
                        manager,
                        java.lang.reflect.Array.get(object, i),
                        expected,
                        visited,
                        seen,
                        depth + 1);
            return;
        }
        if (object instanceof com.threerings.config.ConfigReference<?>) return;
        String name = object.getClass().getName();
        if (name.startsWith("java.")
                || name.startsWith("javax.")
                || name.startsWith("com.threerings.math.")
                || name.startsWith("com.threerings.expr.")
                || name.startsWith("com.threerings.util.")
                || name.startsWith("com.threerings.io.")
                || name.startsWith("com.threerings.editor.")
                || name.startsWith("com.threerings.config.")
                || name.startsWith("com.threerings.opengl.renderer.")
                || name.startsWith("com.samskivert.")
                || !name.startsWith("com.threerings.")) return;
        if (!seen.add(object)) return;
        for (Class<?> type = object.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                if (field.getName().equals("_configs") || field.getName().equals("parameters")) continue;
                boolean modelReference = isModelReferenceField(field);
                field.setAccessible(true);
                Object value = field.get(object);
                if (value == null) continue;
                if (modelReference && value instanceof com.threerings.config.ConfigReference<?> reference)
                    collectModelTransients(manager, reference, expected, visited, depth + 1);
                else if (!(value instanceof com.threerings.config.ConfigReference<?>))
                    collectNestedModelTransients(manager, value, expected, visited, seen, depth + 1);
            }
        }
    }

    private static boolean isModelReferenceField(Field field) {
        Type type = field.getGenericType();
        if (!(type instanceof ParameterizedType parameterized)) return false;
        if (parameterized.getRawType() != com.threerings.config.ConfigReference.class) return false;
        Type[] arguments = parameterized.getActualTypeArguments();
        return arguments.length == 1
                && arguments[0] == com.threerings.opengl.model.config.ModelConfig.class;
    }

    private boolean transientRendered(View view, int actorId, Actor actor) throws Exception {
        var expected = expectedTransients.get(actorId);
        if (expected == null) {
            expected = expectedTransients(actor);
            expectedTransients.put(actorId, expected);
        }
        if (expected.isEmpty()) return false;
        var elements = new ArrayList<com.threerings.opengl.scene.SceneElement>();
        var position = actor.tQ();
        view.scene()
                .getElements(
                        new com.threerings.math.Box(
                                new com.threerings.math.Vector3f(position.x - 16, position.y - 16, -64),
                                new com.threerings.math.Vector3f(position.x + 16, position.y + 16, 64)),
                        elements);
        for (var element : elements) {
            if (!element.getClass().getName().equals("com.threerings.opengl.scene.h$a")
                    || !(element instanceof com.threerings.opengl.model.h model)
                    || model.getConfig() == null
                    || !model.isVisible()) continue;
            Object object = element.getUserObject();
            for (var reference : expected) if (reference.equals(object)) return true;
        }
        return false;
    }

    private static void playing(com.threerings.opengl.model.h model, Set<String> names, int depth) throws Exception {
        if (depth > 8) return;
        for (var animation : model.getPlayingAnimations()) {
            var config = (com.threerings.opengl.model.config.AnimationConfig)
                    field(animation, "_config").get(animation);
            names.add((config == null ? animation.getName() : config.getName()) + "@" + animation.getSpeed());
        }
        for (var child : model.getChildren()) playing(child, names, depth + 1);
    }

    private void capture(String name) throws Exception {
        if (noCapture) return;
        int w = app.getWindowWidth(), h = app.getWindowHeight();
        var pixels = BufferUtils.createByteBuffer(w * h * 3);
        int previousReadBuffer = GL11.glGetInteger(GL11.GL_READ_BUFFER);
        if (tutorialEntryOnly) GL11.glReadBuffer(GL11.GL_FRONT);
        GL11.glReadPixels(0, 0, w, h, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
        if (tutorialEntryOnly) GL11.glReadBuffer(previousReadBuffer);
        var rgb = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = (y * w + x) * 3;
                rgb[(h - y - 1) * w + x] =
                        ((pixels.get(i) & 255) << 16) | ((pixels.get(i + 1) & 255) << 8) | (pixels.get(i + 2) & 255);
            }
        writes.add(images.submit(() -> {
            var image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, w, h, rgb, 0, w);
            ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
            return null;
        }));
    }

    private void finishImages() throws Exception {
        images.shutdown();
        for (var write : writes) write.get(30, TimeUnit.SECONDS);
    }

    private static Field field(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass())
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        throw new NoSuchFieldException(name);
    }

    /** Resolve a method by name through the hierarchy, including non-public declarations. */
    private static java.lang.reflect.Method method(Object object, String name, Class<?>... types) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass())
            try {
                var found = type.getDeclaredMethod(name, types);
                found.setAccessible(true);
                return found;
            } catch (NoSuchMethodException ignored) {
            }
        throw new NoSuchMethodException(name);
    }

    private static final class Confirm implements com.threerings.presents.client.A.a {
        boolean done;
        String reason;

        public void xP() {
            done = true;
        }

        public void aT(String value) {
            reason = value;
            done = true;
        }
    }
}
