import static org.tortodrone.world.TownMovement.DEAD;
import static org.tortodrone.world.TownMovement.DYING;
import static org.tortodrone.world.TownMovement.HURT;

import com.threerings.projectx.client.ProjectXApp;
import com.threerings.projectx.data.actor.Knight;
import com.threerings.projectx.dungeon.data.actor.Dungeoneer;
import com.threerings.projectx.item.config.ItemConfig;
import com.threerings.tudey.data.actor.Actor;
import com.threerings.tudey.dobj.SceneDeltaEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.tortodrone.core.Json;
import org.tortodrone.core.world.InputBits;
import org.tortodrone.core.world.KnightCombat;

/**
 * Stock-client driver for the {@code gftest} graphical scenario.
 *
 * <p>The probe logs the unmodified client into the disposable fixture server, walks the committed
 * test scene {@code test/combat_lab} (its own combat lab plus the station layout), and drives every
 * case through the client's own input or native service call. PASS requires the authoritative
 * server state and the rendered client state
 * to agree; a FAIL records the case, a screenshot, the matching client/server log lines, resets the
 * scene and continues. Only a dead client or fixture server ends the run early.
 */
public final class GfTestProbe {
    private static final int TEST_SCENE = 1500, WEAPON_SLOT = 6;
    /** The authored combat-lab entrance. Every case starts from this fixed floor spot: a knight
     *  that inherits the previous case's position drifts north with each relative spawn and
     *  eventually steps off the walkable floor. */
    private static final float ANCHOR_X = 0.5f, ANCHOR_Y = -0.5f;
    /** Stable identity the sprite key press/release pair shares; only ever compared by the client. */
    private static final int SPRITE_KEY_CODE = 0;

    private static final String KNIGHT = "Town-Knight";
    private static final String SWORD = "Weapon/Sword/Proto Sword";
    private static final String CRYSTAL = "Rarity/Fire Crystal/Cracked";

    private final ProjectXApp app;
    private final Path output;
    private final Path content;
    private final boolean full;
    private final String only;
    private Socket control;
    private BufferedReader controlIn;
    private BufferedWriter controlOut;
    private String lastRefusal = "";

    private final Map<Integer, Actor> authoritative = new LinkedHashMap<>();
    private final Set<Integer> seenActors = new HashSet<>();
    private final List<Future<?>> writes = new ArrayList<>();
    private ExecutorService images;
    private boolean listening, started, finished, passed;
    private long deadline, lastStatus;
    private int world;
    private final boolean authoredCharge;

    private List<GfTestPlan.Case> cases = List.of();
    private int caseIndex = -1;
    private GfTestPlan.Case active;
    private int phase;
    private long caseAt, phaseAt, pressAt, chargeStartedAt;
    private long caseStartedAt, chargeHeldMs, swingStartAt, swingMs;
    private int swingFrames;
    private boolean swingBound;
    private String lastCapture;
    private final Map<String, Long> caseDurations = new LinkedHashMap<>();
    private long readyRoomSince;
    private boolean readyRoomReturned;
    private boolean directTravelRequested;
    private int requestedScene;
    private Confirm confirm;
    private float startX, startY, lastX, lastY;
    private double serverStartX, serverStartY;
    private List<String> dialogWindows = List.of();
    private int stationTry;
    private Map<String, Object> tradeData;
    private Map<String, Object> tradeBefore;
    private TradeDone tradeListener;
    private String tradeResult;
    private float aimRotation, ownRotation;
    private int serverPlayerActivity;
    private int[] spawnIds = new int[0];
    private long hpBefore;
    private double hpBeforeValue;
    private long damageAt;
    private long deathAt;
    private long settledAt;
    private boolean projectilesInFlight;
    private int attempts;
    private int skill;
    private boolean spriteFired, spriteSawClient, spriteSawServer, spriteSawCommand;
    private int spriteMaxActivity, spritePressActivity;
    private long spritePollAt, spriteTraceAt;
    private String spriteTrace = "";
    private double spriteTargetHealth;
    private Set<String> spriteTargetStatus = Set.of();
    private Set<String> spritePlayerStatus = Set.of();
    private long spriteShield;
    private boolean sawActivity, sawAnimation, sawNewActor, sawMonsterReaction;
    private boolean sawHurt, sawServerHurt;
    private float monsterX, monsterY;
    private double maskMatchingHealth, maskOtherHealth, maskMatchingAfter;
    private int expectedActivity;
    private final List<CaseResult> results = new ArrayList<>();
    private Throwable fatal;

    private record CaseResult(String id, String group, String status, String detail, String screenshot) {}

    /**
     * How far from a station's placement the knight is teleported before walking in, as unit
     * directions around it. The staging point is outside every shop's collision circle (radius 1
     * for most Haven shops) and open floor, so the stock controller can walk the rest of the way.
     */
    private static final float STATION_APPROACH = 3f;

    /** Standing distances south of a spawned monster, nearest first. */
    private static final float[] MONSTER_STANDOFF = {1.4f, 1.9f, 2.4f, 3f};

    /**
     * The weapon-case target: a stationary Royal Jelly has health and a hurt reaction but no
     * attack graph, so every weapon can hit it without the target fighting back or moving on its
     * own. The harness raises its health so one hit cannot destroy the target before the damage,
     * knockback and status are read from the authoritative scene.
     */
    private static final String DUMMY_MONSTER = "Monster/Slime/Boss/Royal Jelly";
    /** Authored body radius of {@link #DUMMY_MONSTER}; the impulse lane stops one radius short. */
    private static final float LANE_BODY_RADIUS = 1.5f;

    private static final float DUMMY_HEALTH = 5000f;

    /** A Royal Jelly's 1.5 body radius still contains the knight at this distance, so the
     *  sprite's small source-centred status region connects without standing the target far off. */
    private static final float SPRITE_REACH = 1.2f;

    private static final float[][] STATION_DIRECTIONS = {
        {0, 1}, {0, -1}, {1, 0}, {-1, 0}, {.7071f, .7071f}, {-.7071f, .7071f}, {.7071f, -.7071f}, {-.7071f, -.7071f}
    };

    public static void main(String[] args) throws Exception {
        if (args.length < 4)
            throw new IllegalArgumentException(
                    "Usage: GfTestProbe <server-port> <public-key-file> <capture-dir> <control-port-file> [--full] [--only=<text>]");
        boolean full = Arrays.asList(args).contains("--full");
        boolean authoredCharge = Arrays.asList(args).contains("--authored-charge");
        String only = null;
        for (String arg : args) if (arg.startsWith("--only=")) only = arg.substring("--only=".length());
        Path output = Path.of(args[2]).toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path controlFile = Path.of(args[3]);
        // The plan is derived from the shipped content, not the sandbox's compressed charge
        // timings, so the weapon groups and their representatives stay the stock ones.
        Path planContent = Path.of("content");
        for (String arg : args)
            if (arg.startsWith("--content="))
                planContent = Path.of(arg.substring("--content=".length())).toAbsolutePath();
        long waitUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (!Files.isRegularFile(controlFile) && System.nanoTime() < waitUntil) Thread.sleep(50);
        int port = Integer.parseInt(Files.readString(controlFile).trim());

        System.setProperty("com.threerings.io.enumPolicy", "ORDINAL");
        // Override only this disposable process, before the native application is constructed.
        var configField = Class.forName("com.threerings.projectx.util.a").getDeclaredField("ceF");
        configField.setAccessible(true);
        Object config = configField.get(null);
        var properties = field(config, "Ji");
        var copy = new Properties();
        copy.putAll((Properties) properties.get(config));
        copy.setProperty("server_host", "127.0.0.1");
        copy.setProperty("server_ports", args[0]);
        copy.setProperty("key.public", Files.readString(Path.of(args[1])).trim());
        properties.set(config, copy);
        com.threerings.projectx.client.ProjectXPrefs.setVSyncEnabled(false);
        var app = new ProjectXApp("LanPlayer", "lan-test-password", false, KNIGHT, null, null, null, null);
        compressChargeConfigs(app);
        app.setTitle("Tortodrone disposable gftest session");
        app.setVSyncEnabled(false);
        var windowedMode = new com.threerings.opengl.util.DisplayMode(1024, 600);
        com.threerings.projectx.client.ProjectXPrefs.b(
                new com.threerings.projectx.client.ProjectXPrefs.d(windowedMode, false));
        app.setDisplayMode(windowedMode);
        var probe = new GfTestProbe(app, output, planContent, full, only, authoredCharge, port);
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
        if (probe.fatal != null) throw new AssertionError("gftest failed", probe.fatal);
        if (!probe.passed) throw new AssertionError("gftest cases failed; see report.json");
    }

    private GfTestProbe(
            ProjectXApp app,
            Path output,
            Path content,
            boolean full,
            String only,
            boolean authoredCharge,
            int controlPort)
            throws IOException {
        this.app = app;
        this.output = output;
        this.content = content;
        this.full = full;
        this.only = only;
        this.authoredCharge = authoredCharge;
        this.images = Executors.newSingleThreadExecutor();
        this.deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(full ? 40 : 12);
        this.control = new Socket(InetAddress.getLoopbackAddress(), controlPort);
        this.control.setTcpNoDelay(true);
        this.controlIn = new BufferedReader(new InputStreamReader(control.getInputStream(), StandardCharsets.UTF_8));
        this.controlOut = new BufferedWriter(new OutputStreamWriter(control.getOutputStream(), StandardCharsets.UTF_8));
    }

    private void tick() {
        if (finished) return;
        try {
            long now = System.nanoTime();
            if (now > deadline)
                throw new AssertionError(
                        "gftest timed out at case " + (active == null ? "startup" : active.id()) + " phase " + phase);
            if (!app.Hb().isLoggedOn()) return;
            dismissUplink();
            if (app.Dp() == null || app.GQ() == null) return;
            // Subscribe before leaving the Ready Room: the Haven entry snapshot is delivered to
            // listeners already registered on the long-lived zone object, so subscribing after
            // the move would miss every actor until something happened to move again.
            if (!listening) {
                listening = true;
                app.Dp().a(new com.threerings.tudey.dobj.a() {
                    public void c(SceneDeltaEvent event) {
                        receive(event);
                    }
                });
            }
            if (app.Dp().zoneId == org.tortodrone.core.world.ReadyRoom.ZONE) {
                leaveReadyRoom(now);
                return;
            }
            if (!started) {
                startRun(now);
                return;
            }
            if (now - lastStatus > 5_000_000_000L) {
                lastStatus = now;
                System.out.println("STATE: case=" + (active == null ? "none" : active.id()) + " phase=" + phase
                        + " actors=" + authoritative.size() + " scene=" + sceneId() + " pos=" + position());
            }
            if (active == null) nextCase(now);
            else tickCase(now);
        } catch (Throwable failure) {
            if (active != null) failCase(failure);
            else fatal(failure);
        }
    }

    /**
     * The stock client does not leave the login Ready Room by itself; its rebuilt ready-room view
     * (client {@code ec}) owns the "enter world" action, which is the native
     * {@code com.threerings.projectx.client.aY.Fj()} call. Wait for the view to settle, then use
     * that action exactly once, the same stock path a player's click takes.
     */
    private void leaveReadyRoom(long now) throws Exception {
        if (readyRoomReturned) return;
        if (readyRoomSince == 0) readyRoomSince = now;
        if (now - readyRoomSince < 500_000_000L) return;
        if (app.GQ() == null
                || !Class.forName("com.threerings.projectx.client.ec").isInstance(app.GQ())
                || app.Hf().mS()
                || app.GU()) return;
        app.Hb().bY(com.threerings.projectx.client.aY.class).Fj();
        readyRoomReturned = true;
        System.out.println("READY ROOM: stock enter-world action requested");
    }

    private void dismissUplink() throws Exception {
        var root = app.getRoot();
        if (root == null) return;
        for (int window = root.getWindowCount() - 1; window >= 0; window--)
            if (root.getWindow(window) instanceof com.threerings.projectx.client.UplinkWindow uplink) uplink.dismiss();
    }

    /**
     * The disposable sandbox shortens every weapon's authored charge time so the run does not
     * spend minutes holding a button. The server content and the client's own config must agree,
     * or the client predicts a different attack than the server authorizes; the launcher passes
     * the sandbox value here before login. Only this child process is touched.
     */
    private static void compressChargeConfigs(ProjectXApp app) {
        int target = Integer.getInteger("tortodrone.gftest.charge-ms", 0);
        if (target <= 0) return;
        int changed = 0;
        for (var group : app.getConfigManager().bd(ItemConfig.class))
            for (ItemConfig config : group.kT())
                if (config instanceof ItemConfig.Weapon weapon && weapon.chargeTime > target) {
                    weapon.chargeTime = target;
                    changed++;
                }
        System.out.println(
                "CHARGE: compressed " + changed + " client weapon configs to " + target + " ms for the gftest sandbox");
    }

    private void startRun(long now) throws Exception {
        if (!readyRoomReturned || app.Dp() == null || loading() || !isSceneView()) return;
        // The ready-room return itself cannot be redirected: the server refuses scene requests
        // until it completes and the client holds the Haven view. Ask for the committed test
        // scene the moment that view is up, so the run never idles in town.
        if (sceneId() != TEST_SCENE) {
            if (!directTravelRequested) {
                directTravelRequested = true;
                app.Hf().bn(TEST_SCENE);
                System.out.println("TRAVEL: stock scene request to test scene " + TEST_SCENE);
            }
            return;
        }
        if (!isSceneView() || own() == null || app.Dp().pawnId == 0) return;
        // Fixture member commands are keyed by the scene actor id (the same id the delta
        // snapshot and the renderer use), not by the client connection oid from yd().
        world = app.Dp().pawnId;
        GLFW.glfwFocusWindow(app.getWindow());
        var stations = new ArrayList<Map<String, Object>>();
        var reply = control(Map.of("cmd", "stations", "id", TEST_SCENE));
        if (reply.get("stations") instanceof List<?> list)
            for (Object raw : list) if (raw instanceof Map<?, ?> map) stations.add(stringMap(map));
        cases = GfTestPlan.all(content, stations, full, authoredCharge);
        cases = GfTestPlan.only(cases, only);
        // The sandbox compresses the authored charge time on both sides; the plan's stock
        // value would just hold a fully charged pose longer than the client needs.
        int chargeOverride = Integer.getInteger("tortodrone.gftest.charge-ms", 0);
        if (chargeOverride > 0)
            for (var value : cases)
                if (Boolean.TRUE.equals(value.data().get("charge")))
                    value.data().put("chargeMs", chargeOverride);
        if (cases.isEmpty())
            throw new AssertionError("gftest plan is empty (--only=" + only + ", stations=" + stations.size() + ")");
        started = true;
        System.out.println("PLAN: " + cases.size() + " cases (full=" + full + ", only=" + only + ", stations="
                + stations.size() + ")");
        nextCase(now);
    }

    private void nextCase(long now) throws Exception {
        if (caseIndex + 1 >= cases.size()) {
            finishRun();
            return;
        }
        caseIndex++;
        active = cases.get(caseIndex);
        phase = 0;
        caseAt = phaseAt = now;
        caseStartedAt = System.nanoTime();
        damageAt = 0;
        lastCapture = null;
        chargeHeldMs = 0;
        swingStartAt = 0;
        swingMs = 0;
        swingFrames = 0;
        swingBound = false;
        pressAt = 0;
        confirm = null;
        stationTry = 0;
        tradeData = null;
        tradeBefore = null;
        tradeListener = null;
        tradeResult = null;
        spawnIds = new int[0];
        attempts = 0;
        spriteFired = false;
        spriteSawClient = spriteSawServer = spriteSawCommand = false;
        spriteMaxActivity = 0;
        spritePressActivity = -1;
        spritePollAt = 0;
        spriteTraceAt = 0;
        spriteTargetHealth = 0;
        spriteTargetStatus = Set.of();
        spritePlayerStatus = Set.of();
        spriteShield = 0;
        sawActivity = sawAnimation = sawNewActor = sawMonsterReaction = false;
        sawHurt = sawServerHurt = false;
        deathAt = 0;
        seenActors.clear();
        seenActors.addAll(authoritative.keySet());
        flags(0);
        if (active.skipped()) skipCase(active.skip());
    }

    private void tickCase(long now) throws Exception {
        if (now - caseAt > timeout(active) * 1_000_000_000L)
            throw new AssertionError("case timed out in phase " + phase + " at " + position());
        switch (active.kind()) {
            case "movement" -> movementCase(now);
            case "heating" -> heatingCase(now);
            case "station" -> stationCase(now);
            case "weapon" -> weaponCase(now);
            case "monster" -> monsterCase(now);
            case "damage" -> damageCase(now);
            case "death" -> deathCase(now);
            case "heal-pad" -> healPadCase(now);
            case "charge-config" -> chargeConfigCase(now);
            case "masks" -> masksCase(now);
            case "curse" -> curseCase(now);
            case "player-status" -> playerStatusCase(now);
            case "impulse" -> impulseCase(now);
            case "sprite" -> spriteCase(now);
            default -> throw new AssertionError("Unknown case kind " + active.kind());
        }
    }

    /** Hard backstop for one case. Every inner wait carries its own shorter bound and a specific
     *  message, so this only stops a phase that waits on a missing object forever; it must stay
     *  above the sum of those bounds or a healthy case dies on the backstop instead. */
    private long timeout(GfTestPlan.Case value) {
        return switch (value.kind()) {
            case "movement" -> 30;
            case "heating" -> 55;
            case "station" -> 90;
            case "weapon" -> 40;
            case "monster" -> 40;
            case "damage" -> 40;
            case "death" -> 45;
            case "sprite" -> value.data().get("chance") instanceof Number ? 150 : 50;
            case "heal-pad" -> 30;
            case "charge-config" -> 20;
            case "masks" -> 45;
            case "curse" -> 40;
            case "player-status" -> 40;
            case "impulse" -> 30;
            default -> 40;
        };
    }

    private void movementCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            var own = own();
            if (own == null) return;
            var player = serverPlayer();
            if (player == null) return;
            // The loaded scene can still be finishing its entry pose; a walk pressed during it is
            // dropped. Start the measured window only once both sides report idle.
            if (own.amN() != 0 || integer(player, "activity", 0) != 0) {
                if (now - caseAt > 8_000_000_000L)
                    throw new AssertionError("The knight never settled before the movement case");
                return;
            }
            serverStartX = number(player, "x");
            serverStartY = number(player, "y");
            startX = lastX = own.tQ().x;
            startY = lastY = own.tQ().y;
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            // Re-assert the walk intent every tick; a single poke can be lost to a republished
            // client input frame.
            moveNorth(true);
            if (now - phaseAt < 800_000_000L) return;
            moveNorth(false);
            var own = own();
            var player = serverPlayer();
            if (own == null || player == null) throw new AssertionError("Movement lost the knight");
            double client = Math.hypot(own.tQ().x - startX, own.tQ().y - startY);
            double server = Math.hypot(number(player, "x") - serverStartX, number(player, "y") - serverStartY);
            if (client < 0.4 || server < 0.4)
                throw new AssertionError("Knight did not move: client=" + fmt(client) + " server=" + fmt(server));
            capture("movement");
            passCase("client moved " + fmt(client) + " units, server " + fmt(server));
        }
    }

    private void heatingCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            long item = findItemId(SWORD);
            if (item == 0) throw new AssertionError("Seeded Proto Sword is missing");
            var before = profileItem(SWORD);
            if (before == null) throw new AssertionError("Proto Sword is not in the profile");
            int crystals = crystalCount();
            if (crystals < 1) throw new AssertionError("No crafted fire crystals seeded; count=" + crystals);
            int itemLevel = integer(before, "level", 0);
            if (itemLevel != 0)
                throw new AssertionError("Proto Sword heat fixture is level " + itemLevel + ", expected 0");
            // The stock HUD forge action: preselect the carried LevelItem and open the native Forge
            // window, exactly as the Ready Room forge scenario and the Arsenal button do. The HUD
            // ignores the action until the scene view has attached it, so wait for that.
            var hudType = Class.forName("com.threerings.projectx.client.au");
            var hud = hudType.getMethod("i", Class.forName("com.threerings.projectx.util.x"))
                    .invoke(null, app);
            if (hud == null
                    || !Boolean.TRUE.equals(hud.getClass().getMethod("isAdded").invoke(hud))) {
                if (now - caseAt > 15_000_000_000L)
                    throw new AssertionError("The test scene never attached the native Forge HUD");
                return;
            }
            hudType.getMethod("a", Class.forName("com.threerings.projectx.item.data.LevelItem"))
                    .invoke(hud, app.Dp().items.f(item));
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            Object panel = forgePanel();
            if (panel == null) {
                if (now - phaseAt > 10_000_000_000L)
                    throw new AssertionError("The stock Forge window never opened in the test scene");
                return;
            }
            // The panel publishes its resolved ForgeProps only when the stock button would be
            // enabled; the button itself is an unlabelled obfuscated widget.
            if (field(panel, "bIL").get(panel) == null) {
                if (now - phaseAt > 10_000_000_000L)
                    throw new AssertionError("The stock Forge window stayed unheated with crystals and heat");
                return;
            }
            // aaO() is exactly what the stock btn_forge action runs: the native forge request.
            var forge = panel.getClass().getDeclaredMethod("aaO");
            forge.setAccessible(true);
            forge.invoke(panel);
            phase = 2;
            phaseAt = now;
            return;
        }
        if (phase == 2) {
            if (now - phaseAt < 500_000_000L) return;
            var after = profileItem(SWORD);
            if (after == null) throw new AssertionError("Proto Sword left the profile after forging");
            int level = integer(after, "level", 0);
            if (level < 1) {
                if (now - phaseAt > 15_000_000_000L)
                    throw new AssertionError("Forge consumed no heat; the sword stayed level 0");
                return;
            }
            // The forged level reaches the server object before the client receives its item
            // update, so wait for the two to agree instead of sampling one frame.
            long clientItem = findItemId(SWORD);
            if (clientItem == 0) throw new AssertionError("Forged Proto Sword is absent from the native arsenal");
            Object held = app.Dp().items.f(clientItem);
            int clientLevel = (Integer) held.getClass().getMethod("wH").invoke(held);
            if (clientLevel != level) {
                if (now - phaseAt > 15_000_000_000L)
                    throw new AssertionError("Client shows heat level " + clientLevel + ", server has " + level);
                return;
            }
            int crystals = crystalCount();
            if (crystals != 2) {
                if (now - phaseAt > 15_000_000_000L)
                    throw new AssertionError("Cracked crystals were not consumed exactly once: " + crystals);
                return;
            }
            // The stock forging dialog holds its modal result for three seconds, then shows the
            // success text and its confirm (OK) button. Confirm through that button, then close
            // the Forge window behind it, exactly as a player does.
            var result = forgeResultWindow();
            if (result != null && !forgeResultReady(result)) {
                if (now - phaseAt > 20_000_000_000L)
                    throw new AssertionError("The stock forging dialog never published its result");
                return;
            }
            capture("heating");
            if (result != null) confirmForgeResult(result);
            dismissForgeWindow();
            phase = 3;
            phaseAt = now;
            return;
        }
        if (phase == 3) {
            // A window left open keeps the knight in the stock INVENTORY pose, and every later case
            // that needs an idle knight would wait on it. The native dismiss clears UI_WINDOW on the
            // client's next input frame; wait for that authoritative idle state before passing.
            var player = serverPlayer();
            if (player != null && number(player, "activity") != 0) {
                if (now - phaseAt > 5_000_000_000L)
                    throw new AssertionError("Knight stayed in activity " + number(player, "activity")
                            + " after the Forge window closed");
                return;
            }
            passCase("native Forge window raised Proto Sword to level " + serverLevel(SWORD) + " and left "
                    + crystalCount() + " Cracked crystals");
        }
    }

    private int serverLevel(String config) throws Exception {
        var item = profileItem(config);
        return item == null ? 0 : integer(item, "level", 0);
    }

    /** The open stock Forge window's forge panel, or null while the window is still opening. */
    private Object forgePanel() throws Exception {
        var root = app.getRoot();
        if (root == null) return null;
        for (int i = root.getWindowCount() - 1; i >= 0; i--) {
            var window = root.getWindow(i);
            if (window != null && window.getClass().getName().equals("com.threerings.projectx.item.client.q"))
                return field(window, "bIQ").get(window);
        }
        return null;
    }

    /** The modal stock forging dialog (ui/forge/interface_forging.dat), or null when absent. */
    private Object forgeResultWindow() throws Exception {
        var root = app.getRoot();
        if (root == null) return null;
        for (int i = root.getWindowCount() - 1; i >= 0; i--) {
            var window = root.getWindow(i);
            if (window != null && window.getClass().getName().equals("com.threerings.projectx.item.client.r"))
                return window;
        }
        return null;
    }

    /**
     * The forging dialog only shows its result once the item service response arrived and the
     * stock three second result delay expired. Clicking confirm before then would close it on a
     * still-running forge, so wait for both of its result fields.
     */
    private boolean forgeResultReady(Object window) throws Exception {
        return Boolean.TRUE.equals(field(window, "bhV").get(window))
                && Boolean.TRUE.equals(field(window, "bIU").get(window));
    }

    /** Presses the forging dialog's own confirm button, the client's stock OK action. */
    private void confirmForgeResult(Object window) throws Exception {
        var ui = (com.threerings.opengl.gui.az) method(window, "getInterface").invoke(window);
        Object confirm = ui.getComponent("confirm");
        if (confirm == null) throw new AssertionError("The stock forging dialog has no confirm button");
        ((com.threerings.opengl.gui.e) confirm).doClick();
    }

    private void dismissForgeWindow() throws Exception {
        var root = app.getRoot();
        if (root == null) return;
        for (int i = root.getWindowCount() - 1; i >= 0; i--) {
            var window = root.getWindow(i);
            if (window != null && window.getClass().getName().equals("com.threerings.projectx.item.client.q"))
                window.getClass().getMethod("dismiss").invoke(window);
        }
    }

    private void stationCase(long now) throws Exception {
        var data = active.data();
        String key = String.valueOf(data.get("key"));
        String kind = String.valueOf(data.get("kind"));
        float x = (float) number(data, "x"), y = (float) number(data, "y");
        String expected = GfTestPlan.expectedDialog(kind);
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            // A freshly entered member is still loading and refuses a teleport; wait for the
            // authoritative idle frame, then retry the placement until it lands.
            var player = serverPlayer();
            if (player == null || number(player, "activity") != 0) {
                if (now - caseAt > 10_000_000_000L)
                    throw new AssertionError("Knight never became idle before station " + key + " (activity="
                            + (player == null ? "none" : number(player, "activity")) + ")");
                return;
            }
            dialogWindows = windowClasses();
            stationTry = 0;
            // A station body can be large (the Arsenal zone, the auction capsule) or sit near a
            // wall, so a staging point that the authoritative collision refuses is normal. Skip
            // to the next cardinal or diagonal approach instead of retrying the same one.
            while (stationTry < STATION_DIRECTIONS.length && !stationApproach(stationTry, x, y)) stationTry++;
            if (stationTry >= STATION_DIRECTIONS.length)
                throw new AssertionError("No walkable approach to station " + key + " at " + x + "," + y);
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            // Walk up to the station through the stock controller. Holding a direction turns the
            // knight with its own cursor pick ray, so the prompt appears exactly where a player
            // would get it; a server-side rotation would be overwritten by the next input frame.
            var own = own();
            if (own == null) return;
            moveToward(x - own.tQ().x, y - own.tQ().y, true);
            if (promptMatches(key)) {
                moveToward(0, 0, false);
                phase = 2;
                phaseAt = now;
                return;
            }
            if (now - phaseAt < 2_500_000_000L) return;
            moveToward(0, 0, false);
            // The prompt never appeared here; walk in from the next approach that the collision
            // accepts. Directions the shape refuses are skipped, not retried.
            while (++stationTry < STATION_DIRECTIONS.length && !stationApproach(stationTry, x, y)) {}
            if (stationTry < STATION_DIRECTIONS.length) {
                phaseAt = now;
                return;
            }
            throw new AssertionError("No stock interaction prompt for station " + key + " at " + x + "," + y);
        }
        if (phase == 2) {
            if (now - phaseAt < 150_000_000L) return;
            if (!promptMatches(key)) {
                if (now - phaseAt > 2_000_000_000L)
                    throw new AssertionError("Station " + key + " prompt vanished before the action press");
                return;
            }
            pressAt = now;
            flags(InputBits.ACTION);
            phase = 3;
            return;
        }
        if (phase == 3) {
            if (now - pressAt < 180_000_000L) return;
            flags(0);
            phase = 4;
            phaseAt = now;
            return;
        }
        if (phase == 4) {
            if (expected != null && !expected.isEmpty()) {
                if (!Class.forName(expected).isInstance(app.Dp().sceneDialog)) {
                    if (now - phaseAt > 10_000_000_000L)
                        throw new AssertionError("Station " + key + " opened "
                                + (app.Dp().sceneDialog == null
                                        ? "no dialog"
                                        : app.Dp().sceneDialog.getClass().getName())
                                + ", expected " + expected);
                    return;
                }
                capture("station-" + slug(String.valueOf(data.get("kind"))));
                if (data.get("trade") instanceof Map<?, ?> raw) {
                    tradeData = stringMap(raw);
                    tradeBefore = profile();
                    tradeListener = sendTrade();
                    phase = 6;
                    phaseAt = now;
                    return;
                }
                closeDialog();
                phase = 5;
                phaseAt = now;
                return;
            }
            if (app.Dp().sceneDialog != null) {
                if (now - phaseAt > 10_000_000_000L)
                    throw new AssertionError("Client-window station " + key + " opened a modal dialog "
                            + app.Dp().sceneDialog.getClass().getName());
                return;
            }
            var added = new Windows(dialogWindows, windowClasses()).added();
            if (added.isEmpty()) {
                if (now - phaseAt > 10_000_000_000L)
                    throw new AssertionError("Station " + key + " opened no native client window");
                return;
            }
            capture("station-" + slug(String.valueOf(data.get("kind"))));
            dismissWindows(added);
            passCase("native controller action opened " + added);
            return;
        }
        if (phase == 5) {
            if (app.Dp().sceneDialog != null) {
                if (now - phaseAt > 5_000_000_000L) throw new AssertionError("Stock station dialog did not close");
                return;
            }
            passCase("stock dialog " + expected + " opened and closed through the native scene service"
                    + (tradeResult == null ? "" : " after " + tradeResult));
        }
        if (phase == 6) {
            if (!tradeListener.done) {
                if (now - phaseAt > 20_000_000_000L)
                    throw new AssertionError("The " + tradeData.get("type") + " service did not answer");
                return;
            }
            if (tradeListener.reason != null)
                throw new AssertionError("The " + tradeData.get("type") + " service refused: " + tradeListener.reason);
            phase = 7;
            phaseAt = now;
        }
        if (phase == 7) {
            String detail = tradeReflection(profile());
            if (detail == null) {
                if (now - phaseAt > 10_000_000_000L)
                    throw new AssertionError("The " + tradeData.get("type")
                            + " service answered but the authoritative profile did not change");
                return;
            }
            tradeResult = detail;
            closeDialog();
            phase = 5;
            phaseAt = now;
        }
    }

    /**
     * Drive one native trade service through the open stock dialog. The dialog's own service is
     * the client marshaller, so the request crosses the real wire and the server validates it
     * exactly as it does for a player click.
     */
    private TradeDone sendTrade() throws Exception {
        String type = String.valueOf(tradeData.get("type"));
        Object dialog = app.Dp().sceneDialog;
        String key = String.valueOf(active.data().get("key"));
        if (type.equals("buy")) {
            var reply = control(Map.of("cmd", "goods", "id", TEST_SCENE, "key", key));
            Map<String, Object> chosen = null;
            if (reply.get("goods") instanceof List<?> goods)
                for (Object raw : goods)
                    if (raw instanceof Map<?, ?> map) {
                        var good = stringMap(map);
                        if (String.valueOf(good.get("token")).isEmpty()
                                && (integer(good, "price", 0) > 0 || integer(good, "energy", 0) > 0)) {
                            chosen = good;
                            break;
                        }
                    }
            if (chosen == null) throw new AssertionError("The open shop serves no purchasable good");
            tradeData.put("good", chosen);
            var listener = new ShopTrade();
            var buys = com.google.common.collect.HashMultiset.<Integer>create();
            buys.add(integer(chosen, "index", 0), 1);
            ((com.threerings.projectx.shop.data.ShopDialogInfo) dialog)
                    .shopService.a(buys, com.google.common.collect.HashMultiset.<Long>create(), listener);
            return listener;
        }
        if (type.equals("craft")) {
            var ids = new ArrayList<Long>();
            if (tradeData.get("ingredients") instanceof List<?> ingredients)
                for (Object raw : ingredients)
                    if (raw instanceof Map<?, ?> map) {
                        String config = String.valueOf(stringMap(map).get("config"));
                        long id = itemId(tradeBefore, config);
                        if (id == 0) throw new AssertionError("The grinder profile has no " + config + " ingredient");
                        ids.add(id);
                    }
            var listener = new CraftTrade();
            ((com.threerings.projectx.craft.data.CrafterDialogInfo) dialog)
                    .craftService.a(
                            integer(tradeData, "index", 0),
                            ids.stream().mapToLong(Long::longValue).toArray(),
                            false,
                            listener);
            return listener;
        }
        if (type.equals("unbind")) {
            String config = String.valueOf(tradeData.get("item"));
            long id = itemId(tradeBefore, config);
            if (id == 0) throw new AssertionError("The grinder profile has no " + config);
            tradeData.put("id", id);
            var listener = new CraftTrade();
            ((com.threerings.projectx.craft.data.UnbindDialogInfo) dialog).craftService.c(id, 0, listener);
            return listener;
        }
        throw new AssertionError("Unknown trade type " + type);
    }

    /** Non-null when the authoritative profile reflects the served trade, else null while it lags. */
    private String tradeReflection(Map<String, Object> after) {
        String type = String.valueOf(tradeData.get("type"));
        long crownsBefore = longValue(tradeBefore, "crowns"), crownsAfter = longValue(after, "crowns");
        long energyBefore = longValue(tradeBefore, "energy"), energyAfter = longValue(after, "energy");
        if (type.equals("buy")) {
            var good = stringMap((Map<?, ?>) tradeData.get("good"));
            String item = String.valueOf(good.get("item"));
            long count = integer(good, "count", 1);
            int price = integer(good, "price", 0);
            int energy = integer(good, "energy", 0);
            if (itemCount(after, item) < itemCount(tradeBefore, item) + count) return null;
            if (price > 0 && crownsAfter > crownsBefore - price) return null;
            if (energy > 0 && energyAfter > energyBefore - energy) return null;
            return "bought " + count + " " + item + " for " + price + " crowns and " + energy + " energy";
        }
        if (type.equals("craft")) {
            String output = String.valueOf(tradeData.get("output"));
            if (itemCount(after, output) < itemCount(tradeBefore, output) + 1) return null;
            if (tradeData.get("ingredients") instanceof List<?> ingredients)
                for (Object raw : ingredients)
                    if (raw instanceof Map<?, ?> map) {
                        var ingredient = stringMap(map);
                        String config = String.valueOf(ingredient.get("config"));
                        long needed = integer(ingredient, "count", 1);
                        if (itemCount(after, config) > itemCount(tradeBefore, config) - needed) return null;
                    }
            int crowns = integer(tradeData, "crowns", 0);
            if (crowns > 0 && crownsAfter > crownsBefore - crowns) return null;
            return "crafted 1 " + output + " from the native catalogue recipe";
        }
        if (type.equals("unbind")) {
            String config = String.valueOf(tradeData.get("item"));
            int energy = integer(tradeData, "energy", 0);
            Map<String, Object> item = null;
            if (after.get("items") instanceof List<?> items)
                for (Object raw : items)
                    if (raw instanceof Map<?, ?> map) {
                        var candidate = stringMap(map);
                        if (config.equals(String.valueOf(candidate.get("config")))) {
                            item = candidate;
                            break;
                        }
                    }
            if (item == null || Boolean.TRUE.equals(item.get("bound"))) return null;
            if (energy > 0 && energyAfter > energyBefore - energy) return null;
            return "unbound " + config + " for " + energy + " energy";
        }
        return null;
    }

    private Map<String, Object> profile() throws Exception {
        return control(Map.of("cmd", "profile"));
    }

    private static long itemCount(Map<String, Object> profile, String config) {
        long count = 0;
        if (profile != null && profile.get("items") instanceof List<?> items)
            for (Object raw : items)
                if (raw instanceof Map<?, ?> map && config.equals(String.valueOf(map.get("config"))))
                    count += integer(stringMap(map), "count", 0);
        return count;
    }

    private static long itemId(Map<String, Object> profile, String config) {
        if (profile != null && profile.get("items") instanceof List<?> items)
            for (Object raw : items)
                if (raw instanceof Map<?, ?> map) {
                    var item = stringMap(map);
                    if (config.equals(String.valueOf(item.get("config")))) return longValue(item, "id");
                }
        return 0;
    }

    /** The authored heal pad heals a wounded knight on its native one-second cadence. */
    private void healPadCase(long now) throws Exception {
        var data = active.data();
        float x = (float) number(data, "x"), y = (float) number(data, "y");
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            var player = serverPlayer();
            if (player == null || integer(player, "activity", 0) != 0) {
                if (now - caseAt > 10_000_000_000L)
                    throw new AssertionError("Knight never became idle before the heal-pad case");
                return;
            }
            if (!tryTeleport(x, y)) return;
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            if (now - phaseAt < 700_000_000L) return;
            if (now - phaseAt > 5_000_000_000L)
                throw new AssertionError("The heal-pad wound was refused for five seconds");
            var reply = control(Map.of("cmd", "wound", "id", TEST_SCENE, "world", world, "amount", 40));
            if (!Boolean.TRUE.equals(reply.get("wounded"))) return;
            hpBeforeValue = integer(reply, "hp", 0);
            phase = 2;
            phaseAt = now;
            return;
        }
        var player = serverPlayer();
        if (player != null && health(player) > hpBeforeValue) {
            passCase("the authored heal pad restored health from " + (long) hpBeforeValue + " to " + health(player)
                    + " at " + x + "," + y);
            return;
        }
        if (now - phaseAt > 5_000_000_000L)
            throw new AssertionError("The heal pad did not heal a wounded knight standing at " + x + "," + y);
    }

    /**
     * Client and content must agree on every authored full-charge time. The compressed sandbox
     * overrides both sides, so this only runs in the authored-charge mode where a drift would
     * otherwise turn into a silent timing mismatch.
     */
    private void chargeConfigCase(long now) throws Exception {
        if (phase != 0) return;
        if (!ensureScene(TEST_SCENE, now)) return;
        var authored = GfTestPlan.authoredCharges(content);
        int checked = 0;
        var mismatches = new ArrayList<String>();
        for (var group : app.getConfigManager().bd(ItemConfig.class))
            for (ItemConfig config : group.kT())
                if (config instanceof ItemConfig.Weapon weapon) {
                    Integer expected = authored.get(config.getName());
                    if (expected == null) continue;
                    checked++;
                    if (weapon.chargeTime != expected)
                        mismatches.add(config.getName() + ": client " + weapon.chargeTime + " ms, content " + expected
                                + " ms");
                }
        if (checked == 0) throw new AssertionError("No client weapon config carries an authored charge time");
        if (!mismatches.isEmpty())
            throw new AssertionError("Authored charge times drifted (" + mismatches.size() + " of " + checked + "): "
                    + String.join("; ", mismatches.subList(0, Math.min(5, mismatches.size())))
                    + (mismatches.size() > 5 ? " (+" + (mismatches.size() - 5) + " more)" : ""));
        passCase("the stock client and shipped content agree on the authored charge time of all " + checked
                + " weapons");
    }

    /**
     * One stock hit into a body whose authored damage mask accepts it, then the same hit into a
     * body whose mask does not. Both bodies stand at the same measured point, so the only
     * difference is the exported damage flags: the matching mask must lose health, the other
     * must not.
     */
    private void masksCase(long now) throws Exception {
        var data = active.data();
        String config = String.valueOf(data.get("item"));
        String category = String.valueOf(data.get("category"));
        int matchingMask = integer(data.get("matching"), 1);
        int otherMask = integer(data.get("other"), 8);
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            if (!anchorKnight(now)) return;
            beginWeaponEquip(config, now);
            return;
        }
        if (phase == 1) {
            if (!equipSettled(now, config)) return;
            spawnMaskDummy(category, matchingMask);
            phase = 2;
            phaseAt = now;
            return;
        }
        if (phase == 2 || phase == 5) {
            var target = serverActor(spawnIds[0]);
            if (target == null || view().gk(spawnIds[0]) == null) {
                if (now - phaseAt > 6_000_000_000L) throw new AssertionError("The mask dummy never reached both sides");
                return;
            }
            if (own().amN() != 0) return;
            if (phase == 2) {
                maskMatchingHealth = healthValue(target);
                phase = 3;
            } else {
                maskOtherHealth = healthValue(target);
                phase = 6;
            }
            moveNorth(false);
            flags(InputBits.ACTION);
            phaseAt = now;
            return;
        }
        if (phase == 3) {
            // Release the press so the swing ends, then read the authoritative result.
            if (now - phaseAt > 160_000_000L) flags(0);
            var target = serverActor(spawnIds[0]);
            double value = target == null ? 0 : healthValue(target);
            if (target != null && value >= maskMatchingHealth - 1e-9) {
                if (now - phaseAt > 5_000_000_000L)
                    throw new AssertionError("The mask-" + matchingMask + " dummy took no damage from the exported "
                            + "flags " + integer(data.get("flags"), 0) + " (health " + maskMatchingHealth + ")");
                return;
            }
            maskMatchingAfter = value;
            if (own().amN() != 0) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            phase = 4;
            phaseAt = now;
            return;
        }
        if (phase == 4) {
            // The second body stands where the first one did, so both swings have the same reach.
            if (now - phaseAt < 400_000_000L || own().amN() != 0) return;
            spawnMaskDummy(category, otherMask);
            phase = 5;
            phaseAt = now;
            return;
        }
        if (phase == 6) {
            if (now - phaseAt > 160_000_000L) flags(0);
            if (now - phaseAt < 1_500_000_000L) return;
            var target = serverActor(spawnIds[0]);
            if (target == null) throw new AssertionError("The mask-" + otherMask + " dummy left the scene");
            double value = healthValue(target);
            if (value < maskOtherHealth - 1e-9)
                throw new AssertionError("The mask-" + otherMask + " dummy took damage from a non-matching mask ("
                        + maskOtherHealth + " to " + value + ")");
            capture("system-damage-masks");
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            passCase("stock " + config + " damaged the mask-" + matchingMask + " dummy (health "
                    + String.format(Locale.ROOT, "%.3f", maskMatchingHealth) + " to "
                    + String.format(Locale.ROOT, "%.3f", maskMatchingAfter) + ") and left the mask-" + otherMask
                    + " dummy unchanged at " + String.format(Locale.ROOT, "%.3f", value));
        }
    }

    /** Place one mask dummy at the measured attack point in front of the server's knight. */
    private void spawnMaskDummy(String category, int mask) throws Exception {
        var player = serverPlayer();
        float x = player == null ? own().tQ().x : (float) number(player, "x");
        float y = (player == null ? own().tQ().y : (float) number(player, "y")) + weaponReach(category);
        spawnIds = spawnMonster(DUMMY_MONSTER, x, y, DUMMY_HEALTH, true, mask);
    }

    /** A cursed knight takes the authored self damage when it uses its own marked weapon. */
    private void curseCase(long now) throws Exception {
        var data = active.data();
        String config = String.valueOf(data.get("item"));
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            beginWeaponEquip(config, now);
            return;
        }
        if (phase == 1) {
            if (!equipSettled(now, config)) return;
            var ready = serverPlayer();
            if (ready == null || integer(ready, "activity", 0) != 0) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("The knight never became idle for the curse case");
                return;
            }
            var reply = control(Map.of(
                    "cmd",
                    "apply-status",
                    "id",
                    TEST_SCENE,
                    "world",
                    world,
                    "status",
                    data.get("status"),
                    "power",
                    data.get("power"),
                    "duration",
                    data.get("duration")));
            long item = findItemId(config);
            var cursed = reply.get("cursed") instanceof List<?> list
                    ? list.stream().map(String::valueOf).toList()
                    : List.<String>of();
            // The native curse marks carried weapons; the equipped one must be among them or an
            // attack would never injure its bearer.
            if (!cursed.contains(String.valueOf(item)))
                throw new AssertionError(
                        "The stock curse marked " + cursed + ", not the equipped " + config + " (#" + item + ")");
            hpBefore = (long) number(ready, "hp");
            moveNorth(false);
            flags(InputBits.ACTION);
            phase = 2;
            phaseAt = now;
            return;
        }
        if (phase == 2) {
            // The curse resolves when the attack starts; release the press so the pose ends too.
            if (now - phaseAt > 160_000_000L) flags(0);
            var player = serverPlayer();
            if (player == null) return;
            long hp = (long) number(player, "hp");
            if (hp < hpBefore) {
                if (own().amN() != 0) return;
                capture("system-curse-use");
                control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
                passCase("the stock curse on " + config + " damaged its bearer on use (health " + hpBefore + " to " + hp
                        + ")");
                return;
            }
            if (now - phaseAt > 5_000_000_000L)
                throw new AssertionError("Using the cursed " + config + " never damaged the knight (health " + hp
                        + ", activity " + player.get("activity") + ", flags " + player.get("flags") + ")");
        }
    }

    /** An authored damage-over-time condition burns the knight on its own native cadence. */
    private void playerStatusCase(long now) throws Exception {
        var data = active.data();
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            var reply = control(Map.of(
                    "cmd",
                    "apply-status",
                    "id",
                    TEST_SCENE,
                    "world",
                    world,
                    "status",
                    data.get("status"),
                    "power",
                    data.get("power"),
                    "duration",
                    data.get("duration")));
            if (!Boolean.TRUE.equals(reply.get("ok")))
                throw new AssertionError("Fixture refused the authored status: " + reply.get("error"));
            if (!conditions(reply).contains(String.valueOf(data.get("status"))))
                throw new AssertionError(
                        "The authored " + data.get("status") + " did not land: " + reply.get("status"));
            var player = serverPlayer();
            if (player == null) return;
            hpBefore = (long) number(player, "hp");
            phase = 1;
            phaseAt = now;
            return;
        }
        var player = serverPlayer();
        if (player == null) return;
        long hp = (long) number(player, "hp");
        if (hp < hpBefore) {
            capture("system-player-status");
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            passCase("the authored " + data.get("status") + " burned the knight on its own cadence (health " + hpBefore
                    + " to " + hp + ")");
            return;
        }
        if (now - phaseAt > 5_000_000_000L)
            throw new AssertionError(
                    "The authored " + data.get("status") + " never damaged the knight (health " + hp + ")");
    }

    /**
     * One native impulse down the authored lane must move the dummy and stop it at the static
     * wall. This is the behavior a blast and a vortex rely on: impulses reflect off terrain.
     */
    private void impulseCase(long now) throws Exception {
        var data = active.data();
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            spawnIds = spawnMonster(
                    DUMMY_MONSTER, (float) number(data, "from-x"), (float) number(data, "from-y"), 2000, true);
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            var monster = serverActor(spawnIds[0]);
            if (monster == null || view().gk(spawnIds[0]) == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("The impulse lane dummy never reached both sides");
                return;
            }
            startX = (float) number(monster, "x");
            startY = (float) number(monster, "y");
            control(Map.of(
                    "cmd",
                    "impulse",
                    "id",
                    TEST_SCENE,
                    "target",
                    spawnIds[0],
                    "x",
                    data.get("push-x"),
                    "y",
                    data.get("push-y"),
                    "duration",
                    data.get("push-ms")));
            phase = 2;
            phaseAt = now;
            return;
        }
        if (now - phaseAt < 900_000_000L) return;
        var after = serverActor(spawnIds[0]);
        if (after == null) throw new AssertionError("The impulse removed the lane dummy");
        float x = (float) number(after, "x");
        float moved = (float) Math.hypot(x - startX, number(after, "y") - startY);
        float wallFace = (float) number(data, "wall-x") - (float) number(data, "wall-width") / 2f;
        if (moved < 1f)
            throw new AssertionError("The native impulse moved the lane dummy only "
                    + String.format(Locale.ROOT, "%.2f", moved) + " units");
        if (x > wallFace)
            throw new AssertionError("The native impulse carried the lane dummy through the static wall (x="
                    + String.format(Locale.ROOT, "%.2f", x) + ", wall face "
                    + String.format(Locale.ROOT, "%.2f", wallFace)
                    + ")");
        // The Royal Jelly dummy's authored body radius keeps its center one body width from the
        // face, so a genuine stop sits at the face minus that radius, not merely short of it.
        float contact = wallFace - LANE_BODY_RADIUS;
        if (x < contact - 0.4f)
            throw new AssertionError("The lane dummy stopped short of the static wall (x="
                    + String.format(Locale.ROOT, "%.2f", x) + ", body contact "
                    + String.format(Locale.ROOT, "%.2f", contact)
                    + ")");
        capture("system-impulse");
        control(Map.of("cmd", "clear", "id", TEST_SCENE));
        passCase("the native impulse moved the lane dummy " + String.format(Locale.ROOT, "%.2f", moved)
                + " units from " + String.format(Locale.ROOT, "%.2f", startX) + " and the authored wall stopped it at "
                + String.format(Locale.ROOT, "%.2f", x) + " (face "
                + String.format(Locale.ROOT, "%.2f", wallFace) + ")");
    }

    /** Start equipping a seeded weapon through the stock item service. */
    private void beginWeaponEquip(String config, long now) throws Exception {
        long id = findItemId(config);
        if (id == 0) throw new AssertionError("Seeded weapon " + config + " is missing");
        confirm = new Confirm();
        app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, WEAPON_SLOT, confirm);
        phase = 1;
        phaseAt = now;
    }

    /** True once the native equip answered and the client shows the requested weapon. */
    private boolean equipSettled(long now, String config) throws Exception {
        if (confirm == null || !confirm.done) {
            if (now - phaseAt > 6_000_000_000L) throw new AssertionError("Native weapon equip did not answer");
            return false;
        }
        if (confirm.reason != null) throw new AssertionError("Weapon equip refused: " + confirm.reason);
        var own = own();
        if (own == null) throw new AssertionError("The case lost the knight");
        if (own.amN() != 0) return false;
        var weapon = own instanceof Dungeoneer dungeoneer
                ? field(dungeoneer, "_weapon").get(dungeoneer)
                : null;
        return weapon == null
                || config.equals(
                        ((com.threerings.projectx.item.data.Item) weapon).c(app).getName());
    }

    private static List<String> conditions(Map<String, Object> reply) {
        return reply.get("status") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
    }

    private void weaponCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            // The Ban Stick's authored charged blast also kills its wielder (mask 3), so each
            // weapon case starts from a live, full-health knight just like the other cases.
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            String config = String.valueOf(active.data().get("item"));
            long id = findItemId(config);
            if (id == 0) throw new AssertionError("Seeded weapon " + config + " is missing");
            expectedActivity =
                    Boolean.TRUE.equals(active.data().get("charge")) ? KnightCombat.CHARGED : KnightCombat.NORMAL;
            confirm = new Confirm();
            app.Hb().bY(com.threerings.projectx.item.client.N.class).a(id, WEAPON_SLOT, confirm);
            phase = 1;
            phaseAt = now;
            return;
        }
        var own = own();
        if (own == null) throw new AssertionError("Weapon case lost the knight");
        if (phase == 1) {
            if (confirm == null || !confirm.done) {
                if (now - phaseAt > 6_000_000_000L) throw new AssertionError("Native weapon equip did not answer");
                return;
            }
            if (confirm.reason != null) throw new AssertionError("Weapon equip refused: " + confirm.reason);
            if (own.amN() != 0) return;
            var weapon = own instanceof Dungeoneer dungeoneer
                    ? field(dungeoneer, "_weapon").get(dungeoneer)
                    : null;
            if (weapon != null
                    && !active.target()
                            .equals(((com.threerings.projectx.item.data.Item) weapon)
                                    .c(app)
                                    .getName())) return;
            // A real target in front of the knight turns the case from an animation sample into a
            // stock combat check: server damage, knockback and on-hit status are all measured.
            spawnIds = spawnMonster(
                    DUMMY_MONSTER,
                    own.tQ().x,
                    own.tQ().y + weaponReach(String.valueOf(active.data().get("category"))),
                    DUMMY_HEALTH,
                    true);
            attempts = 0;
            phase = 2;
            phaseAt = now;
            return;
        }
        if (phase == 2) {
            var monster = serverActor(spawnIds[0]);
            var rendered = view().gk(spawnIds[0]);
            if (monster == null || rendered == null || rendered.acL().getConfig() == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("Weapon target " + DUMMY_MONSTER + " never reached the stock client");
                return;
            }
            if (own.amN() != 0) return;
            hpBeforeValue = healthValue(monster);
            monsterX = (float) number(monster, "x");
            monsterY = (float) number(monster, "y");
            sawMonsterReaction = false;
            damageAt = 0;
            sawActivity = sawAnimation = sawNewActor = false;
            seenActors.clear();
            seenActors.addAll(authoritative.keySet());
            moveNorth(false);
            pressAt = now;
            chargeStartedAt = 0;
            settledAt = 0;
            flags(InputBits.ACTION);
            phase = 3;
            return;
        }
        boolean charge = Boolean.TRUE.equals(active.data().get("charge"));
        if (phase == 3) {
            noteActivity(own);
            if (charge) {
                // A non-bomb quick attack becomes CHARGE only after its native rearm, so the
                // hold starts at the observed CHARGE pose, not at the initial press.
                if (chargeStartedAt == 0) {
                    if (own.amN() == KnightCombat.CHARGE) chargeStartedAt = now;
                    else if (now - pressAt > 2_000_000_000L)
                        throw new AssertionError(
                                "Stock charge never started for " + active.target() + " (activity=" + own.amN() + ")");
                    return;
                }
                long required = 1_000_000L * integer(active.data().get("chargeMs"), 2000);
                if (now - chargeStartedAt < required + 100_000_000L) return;
                chargeHeldMs = (now - chargeStartedAt) / 1_000_000L;
            } else if (now - pressAt < 700_000_000L) return;
            swingStartAt = now;
            swingFrames = 0;
            flags(0);
            phase = 4;
            phaseAt = now;
            return;
        }
        if (phase == 4) {
            noteActivity(own);
            if (swingStartAt > 0 && own.amN() != 0) swingFrames++;
            if (authoritative.get(spawnIds[0])
                            instanceof com.threerings.projectx.dungeon.data.actor.Monster clientMonster
                    && (clientMonster.amN() == 1 || clientMonster.amN() == 2)) sawMonsterReaction = true;
            var after = serverActor(spawnIds[0]);
            double afterValue = after == null ? 0 : healthValue(after);
            if (after == null || afterValue < hpBeforeValue - 1e-9) {
                // The authoritative health delta and the knight's own attack activity are separate
                // scene updates, so the damage can reach the stock client a frame before the activity
                // that caused it. Give the renderer the same bounded moment the hurt pose gets.
                if (!sawActivity) {
                    if (damageAt == 0) damageAt = now;
                    if (now - damageAt < 1_500_000_000L) return;
                    throw new AssertionError("Server never reported the " + activityName(expectedActivity)
                            + " activity for " + active.target());
                }
                if (!sawAnimation && !sawNewActor && !sawMonsterReaction)
                    throw new AssertionError(
                            "Client rendered no attack animation, projectile or hit reaction for " + active.target());
                // A charged melee hit resolves its damage when the attack starts, so clearing the
                // case on that frame cuts the only visible charged swing. Let the stock client
                // finish its own charged attack before the next case resets the arena; the bound
                // keeps a stuck pose from stalling the run.
                if (charge && own.amN() != 0) {
                    if (settledAt == 0) settledAt = now;
                    if (now - settledAt < 2_000_000_000L) return;
                    swingBound = true;
                }
                if (swingStartAt > 0) swingMs = (now - swingStartAt) / 1_000_000L;
                if (charge
                        && !"Bomb".equalsIgnoreCase(String.valueOf(active.data().get("category")))
                        && swingFrames < 2)
                    throw new AssertionError("Charged " + active.target() + " resolved but the client showed the "
                            + "swing for only " + swingFrames + " activity sample(s) after release");
                if (swingBound)
                    System.out.println("CHARGE: " + active.id() + " was still swinging at the 2 s capture bound");
                double damage = after == null ? hpBeforeValue : hpBeforeValue - afterValue;
                float moved = after == null
                        ? 0
                        : (float) Math.hypot(number(after, "x") - monsterX, number(after, "y") - monsterY);
                var conditions = after == null ? List.of() : strings(after.get("status"));
                if (captureCase()) capture(active.id());
                control(Map.of("cmd", "clear", "id", TEST_SCENE));
                passCase("stock " + activityName(expectedActivity) + " hit " + DUMMY_MONSTER + " for "
                        + String.format(Locale.ROOT, "%.3f", damage * 100) + "% of max health (server health "
                        + String.format(Locale.ROOT, "%.6f", hpBeforeValue) + " to "
                        + String.format(Locale.ROOT, "%.6f", afterValue) + ")"
                        + (moved > 0.05f ? ", knockback " + String.format(Locale.ROOT, "%.2f", moved) : "")
                        + (conditions.isEmpty() ? "" : ", status " + conditions)
                        + (sawMonsterReaction ? ", hurt animation" : "")
                        + (sawAnimation || sawNewActor ? ", rendered attack" : "")
                        + (charge
                                ? ", charge held " + chargeHeldMs + " ms, swing " + swingMs + " ms over "
                                        + swingFrames + " activity sample(s)"
                                        + (swingBound ? " (2 s bound)" : "")
                                : ""));
                return;
            }
            // Native bombs detonate on their own fuse and bullets keep flying after the animation.
            // A fixed give-up window would retry mid-flight and then feed the fresh target to the
            // late blast, so wait for the attack itself to finish on the client, then give the
            // authoritative delta one frame to land before calling the press a miss.
            if (own.amN() != 0 || attackInFlight()) {
                settledAt = 0;
                return;
            }
            if (settledAt == 0) settledAt = now;
            if (now - settledAt < 250_000_000L) return;
            attempts++;
            if (attempts < 3) {
                // The attack already finished and missed; reset the dummy so the next press starts
                // from a clean target instead of a knocked-back or partially damaged one.
                control(Map.of("cmd", "clear", "id", TEST_SCENE));
                spawnIds = spawnMonster(
                        DUMMY_MONSTER,
                        own.tQ().x,
                        own.tQ().y + weaponReach(String.valueOf(active.data().get("category"))),
                        DUMMY_HEALTH,
                        true);
                phase = 2;
                phaseAt = now;
                return;
            }
            throw new AssertionError("Three stock " + activityName(expectedActivity) + " presses never damaged "
                    + DUMMY_MONSTER + " (health " + String.format(Locale.ROOT, "%.6f", hpBeforeValue)
                    + ", activity=" + own.amN() + ", aim=" + own.tR() + ")");
        }
    }

    /** Stock attack reach, by weapon category, keeping the target clear of its own body radius.
     *  Bombs are planted at the knight's feet, so their target sits just outside the smallest
     *  blast (1.0) plus the Royal Jelly's 1.5 body radius instead of a thrown-weapon reach. */
    private static float weaponReach(String category) {
        return switch (category) {
            case "Handgun", "Wand" -> 4.5f;
            case "Bomb" -> 2f;
            default -> 3f;
        };
    }

    /** The monster the plan case asked for, so the catalogue config stays in one place. */
    private String monsterConfig() {
        return String.valueOf(active.data().get("config"));
    }

    /**
     * Let a real stock monster hit the knight and require the authoritative health drop plus the
     * native hurt reaction on both sides. No harness invincibility is published, so the client
     * only blinks during the stock post-hit window after an actual hit.
     */
    private void damageCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            var own = own();
            if (own == null) return;
            hpBefore = -1;
            spawnIds = spawnMonster(monsterConfig(), own.tQ().x, own.tQ().y + 3.5f, 0, false);
            flags(0);
            phase = 1;
            phaseAt = now;
            return;
        }
        var own = own();
        if (own == null) throw new AssertionError("Damage case lost the knight");
        var player = serverPlayer();
        if (player == null) return;
        var monster = serverActor(spawnIds[0]);
        if (phase == 1) {
            if (monster == null || view().gk(spawnIds[0]) == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("Damage monster " + monsterConfig() + " never reached both sides");
                return;
            }
            hpBefore = (long) number(player, "hp");
            if (hpBefore <= 0) throw new AssertionError("Knight was already dead before the damage case");
            System.out.println("DAMAGE: knight hp " + hpBefore + "/" + (long) number(player, "maxHp")
                    + ", " + monsterConfig() + " at "
                    + String.format(Locale.ROOT, "%.2f,%.2f", number(monster, "x"), number(monster, "y")));
            phase = 2;
            phaseAt = now;
            return;
        }
        long hp = (long) number(player, "hp");
        if (own.amN() == HURT) sawHurt = true;
        if ((int) number(player, "activity") == HURT) sawServerHurt = true;
        if (hp >= hpBefore) return;
        // The client renders the hurt pose a frame or two after the authoritative hp delta. Count
        // that window from the delta itself: the monster may land its first hit long after the
        // case entered the wait phase.
        if (!sawHurt) {
            if (damageAt == 0) damageAt = now;
            if (now - damageAt < 1_500_000_000L) return;
            throw new AssertionError(
                    "Server hp fell from " + hpBefore + " to " + hp + " but the client never showed HURT");
        }
        if (captureCase()) capture("knight-damage");
        control(Map.of("cmd", "clear", "id", TEST_SCENE));
        control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
        passCase("stock " + monsterConfig() + " hit the knight for " + (hpBefore - hp) + " (hp " + hpBefore + " to "
                + hp + "), client HURT" + (sawServerHurt ? " and server HURT" : ""));
    }

    /**
     * Let a stock monster's flame projectile kill the knight and require the native dying and dead
     * activities. The reset revives the disposable knight and clears the killer.
     */
    private void deathCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            // Stand on the authored combat-lab entrance so the placement below has a fixed,
            // walkable spot. The Rocket Puppy is a stationary turret with the stock 1.6 attack
            // range; 1.2 north of the entrance keeps the knight inside it. Its own blast must
            // spare the firing monster while it kills the knight.
            if (!anchorKnight(now)) return;
            // A sprite case earlier in the run leaves its battle sprite equipped. Each case owns
            // its world, and a deployed sprite is not cleared with the scene's actors, so the
            // knight dismisses it through the same native call a player uses to unequip one.
            if (!dismissSprite(now)) return;
            spawnIds = spawnMonster(monsterConfig(), 0.5f, 0.7f, 0, false);
            flags(0);
            phase = 1;
            phaseAt = now;
            return;
        }
        var own = own();
        if (own == null) throw new AssertionError("Death case lost the knight");
        var player = serverPlayer();
        if (player == null) return;
        if (phase == 1) {
            var monster = serverActor(spawnIds[0]);
            if (monster == null || view().gk(spawnIds[0]) == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("Killer monster " + monsterConfig() + " never reached both sides");
                return;
            }
            hpBefore = (long) number(player, "hp");
            System.out.println("DEATH: knight hp " + hpBefore + "/" + (long) number(player, "maxHp") + " against "
                    + monsterConfig());
            phase = 2;
            phaseAt = now;
            return;
        }
        int clientActivity = own.amN();
        int serverActivity = (int) number(player, "activity");
        long hp = (long) number(player, "hp");
        if (clientActivity == DYING || clientActivity == DEAD) sawActivity = true;
        if (serverActivity == DYING || serverActivity == DEAD) sawServerHurt = true;
        if (hp <= 0 && deathAt == 0) {
            // The kill can land long after the monster was confirmed, so the client gets its own
            // window from the moment the server reports the body dead, not from phase entry.
            deathAt = now;
            System.out.println("DEATH: server hp reached " + hp + " after " + (now - phaseAt) / 1_000_000L
                    + " ms, waiting for the client");
        }
        if (hp > 0 || (!sawActivity && now - deathAt < 2_000_000_000L)) return;
        if (!sawActivity)
            throw new AssertionError("Server reports a dead knight but the client never showed DYING or DEAD (activity="
                    + clientActivity + ")");
        // Close placement means the rocket blast overlaps its own muzzle: the stock region damage
        // must spare the firing monster while it kills the knight.
        var killer = serverActor(spawnIds[0]);
        long monsterHp = killer == null ? 0 : health(killer);
        if (monsterHp <= 0 || view().gk(spawnIds[0]) == null)
            throw new AssertionError("Killer " + monsterConfig() + " did not survive its own blast (server hp "
                    + monsterHp + ", client " + (view().gk(spawnIds[0]) == null ? "missing" : "present") + ")");
        if (captureCase()) capture("knight-death");
        control(Map.of("cmd", "clear", "id", TEST_SCENE));
        control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
        passCase("stock " + monsterConfig() + " killed the knight (hp " + hpBefore + " to " + hp + "), client "
                + (clientActivity == DEAD ? "DEAD" : "DYING") + (sawServerHurt ? ", server death activity" : "")
                + ", killer survived at hp " + monsterHp + ", revived by the fixture reset");
    }

    private void monsterCase(long now) throws Exception {
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            if (!anchorKnight(now)) return;
            serverPlayerActivity = 0;
            var sword = findItemId(SWORD);
            if (sword == 0) throw new AssertionError("Seeded Proto Sword is missing");
            confirm = new Confirm();
            app.Hb().bY(com.threerings.projectx.item.client.N.class).a(sword, WEAPON_SLOT, confirm);
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            if (confirm == null || !confirm.done) {
                if (now - phaseAt > 6_000_000_000L) throw new AssertionError("Sword equip did not answer");
                return;
            }
            if (confirm.reason != null) throw new AssertionError("Sword equip refused: " + confirm.reason);
            var own = own();
            if (own == null || own.amN() != 0) return;
            var spawn = spawnFromOwn(active.data());
            if (!(spawn.get("ids") instanceof List<?> list) || list.isEmpty())
                throw new AssertionError("Fixture spawned no actor for " + active.target());
            spawnIds = list.stream().mapToInt(v -> ((Number) v).intValue()).toArray();
            phase = 2;
            phaseAt = now;
            return;
        }
        var monster = serverActor(spawnIds[0]);
        var playerSnapshot = serverPlayer();
        if (playerSnapshot != null)
            serverPlayerActivity = Math.max(serverPlayerActivity, (int) number(playerSnapshot, "activity"));
        if (phase == 2) {
            var own = own();
            if (own == null) throw new AssertionError("Monster case lost the knight");
            var rendered = view().gk(spawnIds[0]);
            if (!authoritative.containsKey(spawnIds[0])
                    || rendered == null
                    || rendered.acL().getConfig() == null) {
                if (now - phaseAt > 5_000_000_000L)
                    throw new AssertionError("Spawned monster never reached the stock client");
                return;
            }
            if (monster == null) {
                if (now - phaseAt > 5_000_000_000L)
                    throw new AssertionError("Spawned monster is missing from the server snapshot");
                return;
            }
            hpBefore = health(monster);
            if (hpBefore <= 0) {
                if (now - phaseAt > 5_000_000_000L)
                    throw new AssertionError("Spawned monster has no authoritative health");
                return;
            }
            if (!standOffMonster((float) number(monster, "x"), (float) number(monster, "y"))) {
                if (now - phaseAt > 2_000_000_000L)
                    throw new AssertionError("No clear standing point south of " + active.target());
                return;
            }
            phase = 3;
            phaseAt = now;
            return;
        }
        if (phase == 3) {
            if (now - phaseAt < 350_000_000L) return;
            var own = own();
            if (own == null) return;
            // The teleport lands the knight south of the monster but keeps its old facing, and a
            // swing only reaches the arc in front of it. Aim through the stock cursor pick ray
            // first, give the controller a frame to turn, then press.
            if (pressAt == 0) {
                var target = serverActor(spawnIds[0]);
                if (target != null) {
                    aimRotation =
                            (float) Math.atan2(number(target, "y") - own.tQ().y, number(target, "x") - own.tQ().x);
                    moveToward(
                            (float) number(target, "x") - own.tQ().x, (float) number(target, "y") - own.tQ().y, false);
                }
                pressAt = now;
                return;
            }
            if (now - pressAt < 200_000_000L) return;
            moveNorth(false);
            ownRotation = own().tR();
            flags(InputBits.ACTION);
            phase = 4;
            return;
        }
        if (phase == 4) {
            if (now - pressAt < 160_000_000L) return;
            flags(0);
            phase = 5;
            phaseAt = now;
            return;
        }
        if (phase == 5) {
            if (now - phaseAt < 750_000_000L) return;
            var after = serverActor(spawnIds[0]);
            boolean hit = after == null || health(after) < hpBefore;
            if (!hit) {
                attempts++;
                if (attempts < 4) {
                    if (after != null) standOffMonster((float) number(after, "x"), (float) number(after, "y"));
                    pressAt = 0;
                    phase = 3;
                    phaseAt = now;
                    return;
                }
                throw new AssertionError("Four stock sword presses never lowered the monster's authoritative health"
                        + " (before=" + hpBefore + " after=" + (after == null ? "gone" : health(after))
                        + " aim=" + aimRotation + " rotation=" + ownRotation + " serverActivity="
                        + serverPlayerActivity + ")");
            }
            var rendered = view().gk(spawnIds[0]);
            if (after != null && (rendered == null || rendered.acL().getConfig() == null))
                throw new AssertionError("Monster health changed but its native sprite disappeared");
            if (captureCase()) capture("monster-" + slug(active.target()));
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            passCase("spawned and rendered " + active.target() + "; stock sword press lowered server health from "
                    + hpBefore + " to " + (after == null ? 0 : health(after)));
        }
    }

    private void spriteCase(long now) throws Exception {
        String config = String.valueOf(active.data().get("config"));
        skill = integer(active.data(), "skill", 1);
        if (phase == 0) {
            if (!ensureScene(TEST_SCENE, now)) return;
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
            if (!anchorKnight(now)) return;
            int id = 0;
            for (var sprite : app.Dp().sprites) if (sprite.PF().getName().equals(config)) id = sprite.vP();
            if (id == 0) throw new AssertionError("Seeded battle sprite " + config + " is missing");
            confirm = new Confirm();
            app.Hb().bY(com.threerings.projectx.sprites.a.a.class).o(id, confirm);
            phase = 1;
            phaseAt = now;
            return;
        }
        if (phase == 1) {
            if (confirm == null || !confirm.done) {
                if (now - phaseAt > 6_000_000_000L) throw new AssertionError("Native sprite equip did not answer");
                return;
            }
            if (confirm.reason != null) throw new AssertionError("Sprite equip refused: " + confirm.reason);
            int sprite = 0;
            for (var owned : app.Dp().sprites) if (owned.PF().getName().equals(config)) sprite = owned.vP();
            if (sprite == 0 || app.Dp().equippedSprite != sprite) return;
            if (clientPet() == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("Equipped sprite has no native SpriteActor");
                return;
            }
            var own = own();
            if (own == null) return;
            // A Royal Jelly body is wide enough to contain the knight at SPRITE_REACH, so the
            // small source-centred status regions still reach it while projectiles have a target.
            spawnIds = spawnMonster(DUMMY_MONSTER, own.tQ().x, own.tQ().y + SPRITE_REACH, DUMMY_HEALTH, true);
            attempts = 0;
            phase = 2;
            phaseAt = now;
            return;
        }
        if (phase == 2) {
            var own = own();
            if (own == null) throw new AssertionError("Sprite case lost the knight");
            var monster = serverActor(spawnIds[0]);
            var rendered = view().gk(spawnIds[0]);
            if (monster == null || rendered == null || rendered.acL().getConfig() == null) {
                if (now - phaseAt > 6_000_000_000L)
                    throw new AssertionError("Sprite target " + DUMMY_MONSTER + " never reached the stock client");
                return;
            }
            // A sprite command is refused while the knight still plays an attack or cooldown pose
            // from the previous case; wait for the idle frame instead of pressing into it.
            if (own.amN() != 0) {
                if (now - phaseAt > 4_000_000_000L)
                    throw new AssertionError(
                            "Knight stayed busy in activity " + own.amN() + " before sprite skill " + skill);
                return;
            }
            var pet = clientPet();
            if (pet == null) return;
            var player = serverPlayer();
            spriteTargetHealth = healthValue(monster);
            spriteTargetStatus = new LinkedHashSet<>(strings(monster.get("status")));
            spritePlayerStatus = player == null ? Set.of() : new LinkedHashSet<>(strings(player.get("status")));
            spriteShield = player == null ? 0 : (long) number(player, "shield");
            spriteFired = false;
            spriteSawClient = false;
            spriteSawServer = false;
            spriteSawCommand = false;
            spriteMaxActivity = 0;
            spriteTrace = "";
            spriteTraceAt = 0;
            spritePressActivity = player == null ? -1 : integer(player, "activity", 0);
            spritePollAt = 0;
            resetSpriteCooldown(pet);
            control(Map.of("cmd", "pet", "id", TEST_SCENE, "world", world));
            moveNorth(false);
            spritePress(skill);
            pressAt = now;
            phase = 3;
            return;
        }
        if (phase == 3) {
            if (now - pressAt < 160_000_000L) return;
            spriteRelease();
            phase = 4;
            phaseAt = now;
            return;
        }
        if (phase == 4) {
            var pet = clientPet();
            var rendered = pet == null ? null : view().gk(pet.vP());
            int activity = pet == null ? 0 : pet.amN();
            spriteMaxActivity = Math.max(spriteMaxActivity, activity);
            if (activity == skill) spriteSawClient = true;
            if (now - spritePollAt > 100_000_000L) {
                spritePollAt = now;
                var player = serverPlayer();
                if (player != null) {
                    serverPlayerActivity = integer(player, "activity", 0);
                    if (InputBits.spriteSkill(integer(player, "flags", 0)) == skill) spriteSawCommand = true;
                }
                if (serverPet(skill)) spriteSawServer = true;
            }
            if (!spriteFired
                    && spriteSawClient
                    && spriteSawServer
                    && rendered != null
                    && rendered.acL().getConfig() != null) spriteFired = true;
            if (now - pressAt <= 1_500_000_000L && now - spriteTraceAt > 180_000_000L) {
                // Sample the in-flight projectiles before the retry clears them.
                spriteTraceAt = now;
                if (spriteTrace.length() < 2_000)
                    spriteTrace += "(" + ((now - pressAt) / 1_000_000) + "ms) " + actorTrace() + " | ";
            }
            // Give the stock projectile or status application the moment it needs to land before
            // reading the authoritative result.
            if (now - pressAt < 900_000_000L) return;
            String effect = spriteEffectObserved();
            if (spriteFired && effect != null) {
                if (captureCase()) capture("sprite-" + slug(config) + "-skill-" + skill);
                passCase("server replicated sprite skill " + skill + " (" + effectKind() + ")"
                        + (effect.isEmpty() ? "" : ", " + effect)
                        + " and the client rendered " + config);
                return;
            }
            long window = spriteWindowNanos(active);
            int maxAttempts = spriteAttempts(active);
            if (now - pressAt > window && attempts + 1 < maxAttempts) {
                // A late pose, a missed release or an authored status chance roll can lose one
                // press; release, clear both the shared recharge and the target, then retry
                // through the same stock key handler.
                attempts++;
                spriteRelease();
                flags(0);
                control(Map.of("cmd", "clear", "id", TEST_SCENE));
                phase = 5;
                phaseAt = now;
                return;
            }
            if (now - pressAt > window + 2_500_000_000L)
                throw new AssertionError("Sprite skill " + skill + " did not converge after "
                        + (attempts + 1) + "/" + maxAttempts + " attempts: clientPose="
                        + spriteMaxActivity + " client=" + spriteSawClient + " server=" + spriteSawServer
                        + " command=" + spriteSawCommand + " effect=" + effectKind() + " observed="
                        + spriteObserved() + " pressActivity=" + spritePressActivity + " activity="
                        + serverPlayerActivity + " trace=" + spriteTrace);
            return;
        }
        if (phase == 5) {
            if (now - phaseAt < 400_000_000L) return;
            var own = own();
            if (own == null) return;
            spawnIds = spawnMonster(DUMMY_MONSTER, own.tQ().x, own.tQ().y + SPRITE_REACH, DUMMY_HEALTH, true);
            phase = 2;
            phaseAt = now;
        }
    }

    private String effectKind() {
        return String.valueOf(active.data().getOrDefault("effect", "none"));
    }

    /** An authored status roll below 1 can miss a cast; deterministic skills do not retry for it. */
    private static long spriteWindowNanos(GfTestPlan.Case value) {
        return value.data().get("chance") instanceof Number ? 5_000_000_000L : 3_500_000_000L;
    }

    /** Total attempts for a sprite case, enough retries that every probabilistic cast missing is
     *  under 1e-4 (19 attempts for Firestorm's three 15% Area rolls per cast). */
    private static int spriteAttempts(GfTestPlan.Case value) {
        if (!(value.data().get("chance") instanceof Number raw)) return 4;
        double chance = Math.max(0, Math.min(1, raw.doubleValue()));
        int rolls = Math.max(1, integer(value.data(), "rolls", 1));
        double perCast = 1 - Math.pow(1 - chance, rolls);
        if (perCast <= 0) return 4;
        if (perCast >= 1) return 4;
        int needed = (int) Math.ceil(Math.log(1e-4) / Math.log(1 - perCast));
        return Math.min(20, Math.max(4, needed));
    }

    /**
     * The authoritative result the plan classified from the skill's stock fire graph, described
     * from the same snapshot that decides it. Null means the effect has not happened yet.
     */
    private String spriteEffectObserved() throws Exception {
        String effect = effectKind();
        if ((effect.equals("damage") || effect.equals("status")) && spawnIds.length == 0) return null;
        switch (effect) {
            case "damage" -> {
                var monster = serverActor(spawnIds[0]);
                if (monster != null && healthValue(monster) >= spriteTargetHealth - 1e-9) return null;
                return "target health " + percent(spriteTargetHealth) + " to "
                        + (monster == null ? "gone" : percent(healthValue(monster)));
            }
            case "status" -> {
                var monster = serverActor(spawnIds[0]);
                if (monster == null) return null;
                var conditions = strings(monster.get("status"));
                String expected = String.valueOf(active.data().getOrDefault("condition", ""));
                var added = new LinkedHashSet<>(conditions);
                added.removeAll(spriteTargetStatus);
                if (!expected.isEmpty() ? !conditions.contains(expected) : added.isEmpty()) return null;
                return "target status " + conditions;
            }
            case "self-status" -> {
                var player = serverPlayer();
                if (player == null) return null;
                var conditions = strings(player.get("status"));
                String expected = String.valueOf(active.data().getOrDefault("condition", ""));
                var added = new LinkedHashSet<>(conditions);
                added.removeAll(spritePlayerStatus);
                if (!expected.isEmpty() ? !conditions.contains(expected) : added.isEmpty()) return null;
                return "knight status " + conditions;
            }
            case "shield" -> {
                var player = serverPlayer();
                if (player == null || number(player, "shield") <= spriteShield) return null;
                return "knight shield " + (long) number(player, "shield");
            }
            default -> {
                return "";
            }
        }
    }

    /** What the target shows right now, for a failed sprite-effect diagnosis. */
    private String spriteObserved() throws Exception {
        switch (effectKind()) {
            case "damage" -> {
                var monster = spawnIds.length == 0 ? null : serverActor(spawnIds[0]);
                return "target health " + percent(spriteTargetHealth) + " to "
                        + (monster == null ? "gone" : percent(healthValue(monster)));
            }
            case "status" -> {
                var monster = spawnIds.length == 0 ? null : serverActor(spawnIds[0]);
                return "target status " + (monster == null ? List.of() : strings(monster.get("status")))
                        + " health " + percent(spriteTargetHealth) + " to "
                        + (monster == null ? "gone" : percent(healthValue(monster)));
            }
            case "self-status" -> {
                var player = serverPlayer();
                return "knight status " + (player == null ? List.of() : strings(player.get("status")));
            }
            case "shield" -> {
                var player = serverPlayer();
                return "knight shield " + (player == null ? 0 : (long) number(player, "shield"));
            }
            default -> {
                return effectKind().equals("none") ? "no server-side effect" : "";
            }
        }
    }

    /**
     * Press one battle-sprite skill through the client's own key handler.
     *
     * <p>The 2026-12-22 client rebuilds the sprite-skill field from its local command queue every
     * input tick ({@code To()}), so poking {@code _flags} is wiped before the frame is published.
     * A real sprite key press goes through {@code keyPressed -> n.az(keycode, skill)}, which
     * enqueues the command and authors the field exactly as the shipped client does; the matching
     * {@code keyReleased -> n.eC(keycode)} retires it. No queue state is written directly.
     */
    private void spritePress(int skill) throws Exception {
        Object controller = view().acn();
        controller.getClass().getMethod("az", int.class, int.class).invoke(controller, SPRITE_KEY_CODE, skill - 1);
    }

    private void spriteRelease() throws Exception {
        Object controller = view().acn();
        controller.getClass().getMethod("eC", int.class).invoke(controller, SPRITE_KEY_CODE);
    }

    private void resetSpriteCooldown(Object pet) throws Exception {
        Arrays.fill((int[]) field(pet, "_nextSkill").get(pet), 0);
    }

    private void passCase(String detail) throws Exception {
        caseDurations.put(active.id(), (System.nanoTime() - caseStartedAt) / 1_000_000L);
        results.add(new CaseResult(active.id(), active.group(), "PASS", detail, lastCapture));
        System.out.println("CASE PASS " + active.id() + " :: " + detail);
        active = null;
        flags(0);
        if (caseIndex + 1 >= cases.size()) finishRun();
    }

    private void skipCase(String reason) throws Exception {
        caseDurations.put(active.id(), (System.nanoTime() - caseStartedAt) / 1_000_000L);
        results.add(new CaseResult(active.id(), active.group(), "SKIP", reason, null));
        System.out.println("CASE SKIP " + active.id() + " :: " + reason);
        active = null;
        if (caseIndex + 1 >= cases.size()) finishRun();
    }

    private void failCase(Throwable failure) {
        try {
            flags(0);
        } catch (Exception ignored) {
        }
        try {
            String name = "fail-" + active.id();
            try {
                capture(name);
                flushImages();
            } catch (Throwable ignored) {
            }
            String detail = failure.getMessage() == null ? failure.toString() : failure.getMessage();
            caseDurations.put(active.id(), (System.nanoTime() - caseStartedAt) / 1_000_000L);
            results.add(new CaseResult(active.id(), active.group(), "FAIL", detail, name + ".png"));
            System.out.println("CASE FAIL " + active.id() + " :: " + detail);
            logContext(active);
            try {
                reset();
            } catch (Throwable resetFailure) {
                // One failed reset must not end the run: keep the case's FAIL, restore what we
                // can for the next case, and let the client/server-death checks decide.
                System.out.println("RESET: " + active.id() + " failed: " + resetFailure);
                try {
                    flags(0);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable resetFailure) {
            System.out.println("CASE FAIL cleanup: " + active.id() + " :: " + resetFailure);
        }
        active = null;
        try {
            if (caseIndex + 1 >= cases.size()) finishRun();
        } catch (Throwable finishFailure) {
            fatal(finishFailure);
        }
    }

    private void fatal(Throwable failure) {
        if (fatal != null) return;
        fatal = failure;
        finished = true;
        try {
            writeReport();
        } catch (IOException ignored) {
        }
        System.out.println("FAIL: gftest aborted: " + failure);
        app.shutdown();
    }

    private void finishRun() throws Exception {
        if (finished) return;
        finished = true;
        flags(0);
        finishImages();
        writeReport();
        long pass = results.stream().filter(r -> r.status().equals("PASS")).count();
        long skip = results.stream().filter(r -> r.status().equals("SKIP")).count();
        long fail = results.stream().filter(r -> r.status().equals("FAIL")).count();
        System.out.println("SUMMARY: pass=" + pass + " fail=" + fail + " skip=" + skip + " total=" + results.size());
        for (var result : results)
            if (result.status().equals("SKIP"))
                System.out.println("SKIPPED: " + result.id() + " :: " + result.detail());
        results.stream()
                .sorted(Comparator.comparingLong((CaseResult r) -> caseDurations.getOrDefault(r.id(), 0L))
                        .reversed())
                .limit(5)
                .forEach(r -> System.out.println(
                        "SLOWEST: " + r.id() + " " + caseDurations.getOrDefault(r.id(), 0L) + " ms"));
        System.out.println("REPORT: " + output.resolve("report.json"));
        if (fail > 0) {
            passed = false;
            System.out.println("FAIL: " + fail + " of " + results.size() + " gftest cases failed");
            app.shutdown();
            return;
        }
        long captured = results.stream()
                .filter(r -> r.screenshot() != null && !r.screenshot().isEmpty())
                .count();
        passed = true;
        System.out.println("PASS: stock client gftest drove " + pass + " cases through real input and native services"
                + (captured == 0 ? "" : ", " + captured + " captured screenshot(s)")
                + (skip == 0 ? "" : " with " + skip + " documented skip(s)"));
        app.shutdown();
    }

    private void reset() throws Exception {
        flags(0);
        if (app.Dp() != null && app.Dp().sceneDialog != null) {
            try {
                closeDialog();
            } catch (Throwable ignored) {
            }
        }
        if (sceneId() == TEST_SCENE) {
            control(Map.of("cmd", "clear", "id", TEST_SCENE));
            control(Map.of("cmd", "heal", "id", TEST_SCENE, "world", world, "amount", 100000));
        }
    }

    private void writeReport() throws IOException {
        if (!Files.isDirectory(output)) Files.createDirectories(output);
        var report = new LinkedHashMap<String, Object>();
        report.put("scenario", "gftest");
        report.put("full", full);
        report.put("only", only == null ? "" : only);
        report.put("finishedAt", java.time.Instant.now().toString());
        report.put("aborted", fatal == null ? "" : fatal.toString());
        long pass = results.stream().filter(r -> r.status().equals("PASS")).count();
        long skip = results.stream().filter(r -> r.status().equals("SKIP")).count();
        long fail = results.stream().filter(r -> r.status().equals("FAIL")).count();
        report.put("totals", Map.of("pass", pass, "fail", fail, "skip", skip, "total", results.size()));
        var rows = new ArrayList<Map<String, Object>>();
        for (var result : results) {
            var row = new LinkedHashMap<String, Object>();
            var plan = cases.stream()
                    .filter(c -> c.id().equals(result.id()))
                    .findFirst()
                    .orElse(null);
            row.put("id", result.id());
            row.put("group", result.group());
            if (plan != null) {
                row.put("kind", plan.kind());
                row.put("target", plan.target());
                row.put("data", plan.data());
                if (plan.skipped()) row.put("skip", plan.skip());
            }
            row.put("status", result.status());
            row.put("detail", result.detail());
            row.put("durationMs", caseDurations.getOrDefault(result.id(), 0L));
            row.put("screenshot", result.screenshot() == null ? "" : result.screenshot());
            rows.add(row);
        }
        report.put("cases", rows);
        Files.writeString(output.resolve("report.json"), Json.stringify(report, 32) + "\n");
    }

    private void logContext(GfTestPlan.Case value) {
        Path session = output.getParent();
        for (String name : List.of("client.log", "server.log")) {
            Path log = session.resolve(name);
            if (!Files.isRegularFile(log)) continue;
            try {
                var lines = Files.readAllLines(log);
                var matching = new ArrayList<String>();
                for (String line : lines)
                    if (line.contains(value.id())
                            || line.contains(value.target())
                            || line.contains("Exception")
                            || line.contains("ERROR")) matching.add(line);
                System.out.println("LOG " + name + " (last " + Math.min(8, matching.size()) + " matching lines)");
                for (int i = Math.max(0, matching.size() - 8); i < matching.size(); i++)
                    System.out.println("LOG " + name + ": " + matching.get(i));
            } catch (IOException ignored) {
            }
        }
    }

    private boolean captureCase() {
        return !full || caseIndex % 12 == 0;
    }

    private boolean ensureScene(int id, long now) throws Exception {
        if (!isSceneView() || loading()) return false;
        if (sceneId() == id && own() != null) return true;
        if (requestedScene != id) {
            requestedScene = id;
            app.Hf().bn(id);
        }
        return false;
    }

    private boolean isSceneView() throws Exception {
        return app.GQ() != null && Class.forName("com.threerings.tudey.a.i").isInstance(app.GQ());
    }

    private boolean loading() {
        return app.Hf().mS() || app.GU();
    }

    private int sceneId() {
        try {
            if (!isSceneView()) return 0;
            return view().sceneId();
        } catch (Exception unavailable) {
            return 0;
        }
    }

    private View view() {
        return new View(app.GQ());
    }

    /**
     * The local knight in whatever scene is loaded. Dungeon scenes replicate a {@link Dungeoneer}
     * and Haven a plain {@link Knight}; both extend the same native pawn, so position, rotation
     * and activity are read from the shared base.
     */
    private Knight own() {
        try {
            if (app.Dp() == null) return null;
            var pawn = authoritative.get(app.Dp().pawnId);
            return pawn instanceof Knight value ? value : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private com.threerings.projectx.dungeon.data.actor.SpriteActor clientPet() {
        for (var actor : authoritative.values())
            if (actor instanceof com.threerings.projectx.dungeon.data.actor.SpriteActor sprite) return sprite;
        return null;
    }

    private String position() {
        var own = own();
        return own == null ? "0.00,0.00" : fmt(own.tQ().x) + "," + fmt(own.tQ().y);
    }

    /**
     * The stock client and the server must name the same interaction target and action. The
     * client derives its prompt from the replicated actor and the server publishes its own, so
     * both sides are read and compared before the harness presses the real action key.
     */
    private boolean promptMatches(String key) throws Exception {
        var own = own();
        if (own == null) return false;
        Object prompt = field(own, "_actionEntity").get(own);
        if (prompt == null) return false;
        var action = own.QI();
        var server = serverPrompt();
        if (!(server.get("prompt") instanceof Map<?, ?> raw)) return false;
        var value = stringMap(raw);
        String published = String.valueOf(value.get("action"));
        if (action == null
                || published.isEmpty()
                || !action.getClass().getSimpleName().equals(published)) return false;
        if (prompt instanceof com.threerings.tudey.data.EntityKey.Actor actor)
            return integer(value, "actor", 0) == actor.vP()
                    && String.valueOf(value.get("key")).equals(key);
        if (prompt instanceof com.threerings.tudey.data.EntityKey.Entry entry)
            return String.valueOf(entry.getKey()).equals(String.valueOf(value.get("entry")));
        return false;
    }

    private Map<String, Object> serverPrompt() throws Exception {
        return control(Map.of("cmd", "prompt", "id", sceneId(), "world", world));
    }

    /**
     * Stand south of a spawned monster, clear of its own collision shape. Large catalogue bodies
     * (a battlepod) reject the sword's normal 1.4 unit reach as an overlapping teleport, so try a
     * short ladder of standoffs and keep the first that the authoritative collision accepts.
     */
    private boolean standOffMonster(float x, float y) throws Exception {
        for (float distance : MONSTER_STANDOFF) if (tryTeleport(x, y - distance)) return true;
        return false;
    }

    private void teleport(float x, float y) throws Exception {
        teleport(x, y, 0f);
    }

    private void teleport(float x, float y, float rotation) throws Exception {
        control(Map.of("cmd", "teleport", "id", sceneId(), "world", world, "x", x, "y", y, "rotation", rotation));
    }

    /**
     * Teleport, reporting a refusal instead of throwing. The fixture refuses while the member is
     * still loading a freshly entered scene, so a caller that can wait may simply retry.
     */
    private boolean tryTeleport(float x, float y) throws Exception {
        return tryTeleport(x, y, 0f);
    }

    private boolean tryTeleport(float x, float y, float rotation) throws Exception {
        try {
            teleport(x, y, rotation);
            lastRefusal = "";
            return true;
        } catch (java.io.IOException refused) {
            lastRefusal = refused.getMessage();
            return false;
        }
    }

    /** Dismiss any equipped battle sprite through the native unequip call and wait for the
     *  profile to settle; the weapon and monster cases never touch sprites, but the sprite cases
     *  equip one and never undeploy it. */
    private boolean dismissSprite(long now) throws Exception {
        if (app.Dp().equippedSprite == 0) return true;
        if (confirm == null) {
            confirm = new Confirm();
            app.Hb().bY(com.threerings.projectx.sprites.a.a.class).o(0, confirm);
        }
        if (!confirm.done) {
            if (now - caseAt > 6_000_000_000L) throw new AssertionError("Native sprite dismissal did not answer");
            return false;
        }
        if (confirm.reason != null) throw new AssertionError("Sprite dismissal refused: " + confirm.reason);
        if (now - caseAt > 6_000_000_000L)
            throw new AssertionError(
                    "Client still reports equipped sprite " + app.Dp().equippedSprite + " after the native dismissal");
        return false;
    }

    /** Return the knight to the authored entrance, retrying while the member is still loading. */
    private boolean anchorKnight(long now) throws Exception {
        if (tryTeleport(ANCHOR_X, ANCHOR_Y, 0f)) return true;
        if (now - caseAt > 3_000_000_000L)
            throw new AssertionError("Fixture refused the authored combat-lab entrance " + ANCHOR_X + "," + ANCHOR_Y
                    + (lastRefusal.isEmpty() ? "" : " (" + lastRefusal + ")"));
        return false;
    }

    /** Place the knight {@link #STATION_APPROACH} away on one approach direction. */
    private boolean stationApproach(int index, float x, float y) throws Exception {
        float dx = STATION_DIRECTIONS[index][0], dy = STATION_DIRECTIONS[index][1];
        return tryTeleport(x + dx * STATION_APPROACH, y + dy * STATION_APPROACH, 0);
    }

    /** Spawn one fixture monster at a world point with an optional harness health override. */
    private int[] spawnMonster(String config, float x, float y, float health, boolean passive) throws Exception {
        return spawnMonster(config, x, y, health, passive, 0);
    }

    private int[] spawnMonster(String config, float x, float y, float health, boolean passive, int mask)
            throws Exception {
        var command = new java.util.HashMap<String, Object>();
        command.put("cmd", "spawn");
        command.put("id", TEST_SCENE);
        command.put("ref", config);
        command.put("x", x);
        command.put("y", y);
        command.put("rotation", 0f);
        command.put("count", 1);
        command.put("health", health);
        command.put("passive", passive);
        if (mask != 0) command.put("damage-mask", mask);
        if (active != null && active.data().get("attack-distance") instanceof Number distance)
            command.put("attack-distance", distance.floatValue());
        Map<String, Object> reply;
        try {
            reply = control(command);
        } catch (IOException refused) {
            throw new AssertionError("Fixture refused " + config + " at " + x + "," + y + ": " + refused.getMessage());
        }
        if (!(reply.get("ids") instanceof List<?> list) || list.isEmpty())
            throw new AssertionError("Fixture spawned no actor for " + config);
        return list.stream().mapToInt(v -> ((Number) v).intValue()).toArray();
    }

    private Map<String, Object> spawnFromOwn(Map<String, Object> data) throws Exception {
        var own = own();
        var player = serverPlayer();
        float x = own == null ? 0 : own.tQ().x;
        float y = own == null ? 0 : own.tQ().y;
        if (player != null) {
            x = (float) number(player, "x");
            y = (float) number(player, "y");
        }
        return control(Map.of(
                "cmd",
                "spawn",
                "id",
                TEST_SCENE,
                "ref",
                data.get("config"),
                "x",
                x,
                "y",
                y + 2.2f,
                "rotation",
                0f,
                "count",
                1,
                "passive",
                true));
    }

    private Map<String, Object> serverPlayer() throws Exception {
        var snapshot = control(Map.of("cmd", "snapshot", "id", sceneId()));
        if (snapshot.get("players") instanceof List<?> players)
            for (Object raw : players)
                if (raw instanceof Map<?, ?> map && KNIGHT.equals(String.valueOf(map.get("name"))))
                    return stringMap(map);
        return null;
    }

    /** Compact positions of the live combat actors, for a failed sprite-effect diagnosis. */
    private String actorTrace() throws Exception {
        var snapshot = control(Map.of("cmd", "snapshot", "id", TEST_SCENE));
        var out = new StringBuilder();
        if (snapshot.get("players") instanceof List<?> players)
            for (Object raw : players)
                if (raw instanceof Map<?, ?> map && KNIGHT.equals(String.valueOf(map.get("name")))) {
                    var player = stringMap(map);
                    out.append("knight@")
                            .append(fmt(number(player, "x")))
                            .append(',')
                            .append(fmt(number(player, "y")))
                            .append(" rot=")
                            .append(fmt(number(player, "rotation")))
                            .append(" | ");
                }
        if (snapshot.get("actors") instanceof List<?> actors)
            for (Object raw : actors)
                if (raw instanceof Map<?, ?> map) {
                    var actor = stringMap(map);
                    String kind = String.valueOf(actor.getOrDefault("kind", ""));
                    boolean projectile = Boolean.TRUE.equals(actor.get("projectile"));
                    if (!kind.equals("Monster") && !kind.equals("Bullet") && !kind.equals("Bomb") && !projectile)
                        continue;
                    if (kind.isEmpty()) kind = "shot";
                    if (!out.isEmpty()) out.append(' ');
                    out.append(kind)
                            .append('#')
                            .append(integer(actor, "id", 0))
                            .append('@')
                            .append(fmt(number(actor, "x")))
                            .append(',')
                            .append(fmt(number(actor, "y")))
                            .append('=')
                            .append(String.valueOf(actor.getOrDefault("config", "")))
                            .append(" hp=")
                            .append(fmt(healthValue(actor)))
                            .append(" st=")
                            .append(actor.getOrDefault("status", List.of()));
                }
        return out.toString();
    }

    private Map<String, Object> serverActor(int id) throws Exception {
        var snapshot = control(Map.of("cmd", "snapshot", "id", TEST_SCENE));
        Map<String, Object> found = null;
        boolean projectiles = false;
        if (snapshot.get("actors") instanceof List<?> actors)
            for (Object raw : actors)
                if (raw instanceof Map<?, ?> map) {
                    String kind = String.valueOf(map.get("kind"));
                    if (kind.equals("Bomb") || kind.equals("Bullet") || Boolean.TRUE.equals(map.get("projectile")))
                        projectiles = true;
                    if (((Number) map.get("id")).intValue() == id) found = stringMap(map);
                }
        projectilesInFlight = projectiles;
        return found;
    }

    /** True while a stock projectile the knight launched is still live in the authoritative scene. */
    private boolean attackInFlight() {
        return projectilesInFlight;
    }

    private boolean serverPet(int skill) throws Exception {
        var snapshot = control(Map.of("cmd", "snapshot", "id", TEST_SCENE));
        if (snapshot.get("actors") instanceof List<?> actors)
            for (Object raw : actors)
                if (raw instanceof Map<?, ?> map) {
                    var actor = stringMap(map);
                    if (String.valueOf(actor.getOrDefault("config", "")).contains("Sprite")
                            && integer(actor, "activity", 0) == skill) return true;
                }
        return false;
    }

    /** Stacked Cracked fire crystals in the profile, the fixture's forge currency. */
    private int crystalCount() throws Exception {
        var stack = profileItem(CRYSTAL);
        return stack == null ? 0 : integer(stack, "count", 0);
    }

    private Map<String, Object> profileItem(String config) throws Exception {
        var profile = control(Map.of("cmd", "profile"));
        if (profile.get("items") instanceof List<?> items)
            for (Object raw : items)
                if (raw instanceof Map<?, ?> map && config.equals(String.valueOf(map.get("config"))))
                    return stringMap(map);
        return null;
    }

    private long findItemId(String config) {
        if (config == null || app.Dp() == null) return 0;
        for (var item : app.Dp().items) if (item.c(app).getName().equals(config)) return item.acC();
        return 0;
    }

    private long health(Map<String, Object> actor) {
        Object hp = actor.get("hp");
        if (hp instanceof Number number) return number.longValue();
        Object health = actor.get("health");
        return health instanceof Number number ? number.longValue() : 0;
    }

    /**
     * Full-precision health for a scene entity. Monsters publish a normalized fraction; truncating
     * that to a long both misreports a scratch as "1 to 0" and hides a follow-up hit on an
     * already-damaged target (0.5 to 0.499 still truncates to the same number). Comparing the
     * fraction keeps the damage verdict and the reported drop exact.
     */
    private double healthValue(Map<String, Object> actor) {
        Object hp = actor.get("hp");
        if (hp instanceof Number number) return number.doubleValue();
        Object health = actor.get("health");
        return health instanceof Number number ? number.doubleValue() : 0;
    }

    private void noteActivity(Knight own) throws Exception {
        if (own.amN() == expectedActivity) {
            sawActivity = true;
            if (activityPlaying(view().PO(), expectedActivity)) sawAnimation = true;
        }
    }

    private static boolean activityPlaying(Sprite sprite, int activity) throws Exception {
        if (sprite == null) return false;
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

    private static Field uniqueField(Object target, Class<?> fieldType) throws Exception {
        Field found = null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass())
            for (Field candidate : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                        || !fieldType.isAssignableFrom(candidate.getType())) continue;
                if (found != null)
                    throw new IllegalStateException("Ambiguous native field of type " + fieldType.getName());
                found = candidate;
            }
        if (found == null) throw new NoSuchFieldException(fieldType.getName());
        found.setAccessible(true);
        return found;
    }

    private void closeDialog() throws Exception {
        Object place = field(app.GQ(), "cbu").get(app.GQ());
        Object service = field(place, "projectXSceneService").get(place);
        service.getClass().getMethod("Q", long.class).invoke(service, app.Dp().sceneDialogCreated);
    }

    private List<String> windowClasses() {
        var names = new ArrayList<String>();
        for (int i = 0; i < app.getRoot().getWindowCount(); i++) {
            var window = app.getRoot().getWindow(i);
            names.add(window.getClass().getName());
        }
        return names;
    }

    private record Windows(List<String> before, List<String> after) {
        List<String> added() {
            var added = new ArrayList<>(after);
            for (String name : before) added.remove(name);
            return added;
        }
    }

    private void dismissWindows(List<String> classes) throws Exception {
        for (int i = app.getRoot().getWindowCount() - 1; i >= 0; i--) {
            var window = app.getRoot().getWindow(i);
            if (!classes.contains(window.getClass().getName())) continue;
            try {
                window.getClass().getMethod("dismiss").invoke(window);
            } catch (NoSuchMethodException noDismiss) {
                /* Some stock windows close through their own action; leave them for the next case. */
            }
        }
    }

    private void receive(SceneDeltaEvent event) {
        if (event.anc() != null)
            for (var actor : event.anc())
                if (actor.PF() != null && !seenActors.contains(actor.vP())) {
                    seenActors.add(actor.vP());
                    if (active != null && active.kind().equals("weapon")) sawNewActor = true;
                }
        if (event.ana() == 0) authoritative.clear();
        if (event.anc() != null) for (var actor : event.anc()) authoritative.put(actor.vP(), (Actor) actor.copy(null));
        if (event.and() != null)
            for (var delta : event.and()) {
                Actor old = authoritative.get(delta.vP());
                if (old != null) authoritative.put(delta.vP(), (Actor) delta.apply(old));
            }
        if (event.ane() != null) for (int id : event.ane()) authoritative.remove(id);
    }

    private void flags(int value) throws Exception {
        Object controller = view().acn();
        field(controller, "_flags").setInt(controller, value);
    }

    private void moveNorth(boolean moving) throws Exception {
        var view = view();
        Object controller = view.acn();
        float[] axes = (float[]) field(controller, "chj").get(controller);
        Arrays.fill(axes, 0);
        axes[0] = 1;
        face(view, axes);
        if (!moving) Arrays.fill(axes, 0);
        flags(moving ? InputBits.MOVING : 0);
    }

    private void moveToward(float dx, float dy, boolean moving) throws Exception {
        var view = view();
        Object controller = view.acn();
        float[] axes = (float[]) field(controller, "chj").get(controller);
        Arrays.fill(axes, 0);
        float length = (float) Math.hypot(dx, dy);
        if (length > 0) {
            dx /= length;
            dy /= length;
            if (dy > 0) axes[0] = dy;
            else axes[1] = -dy;
            if (dx > 0) axes[3] = dx;
            else axes[2] = -dx;
            face(view, axes);
        }
        if (!moving) Arrays.fill(axes, 0);
        flags(moving ? InputBits.MOVING : 0);
    }

    private static final com.threerings.math.Vector3f FACE_POINT = new com.threerings.math.Vector3f();
    private static Method facePickRay;

    /** Aim the stock controller at a world direction through its own cursor pick ray. */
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
            float aimX = target.x + dx * 2f, aimY = target.y + dy * 2f;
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

    private String capture(String name) throws Exception {
        int w = app.getWindowWidth(), h = app.getWindowHeight();
        var pixels = BufferUtils.createByteBuffer(w * h * 3);
        GL11.glReadPixels(0, 0, w, h, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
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
        lastCapture = name + ".png";
        return lastCapture;
    }

    private void flushImages() throws Exception {
        for (var write : List.copyOf(writes)) write.get(30, TimeUnit.SECONDS);
    }

    private void finishImages() throws Exception {
        images.shutdown();
        flushImages();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> control(Map<String, Object> request) throws IOException {
        controlOut.write(Json.stringify(request));
        controlOut.write('\n');
        controlOut.flush();
        String line = controlIn.readLine();
        if (line == null) throw new IOException("Fixture server closed the control channel");
        Object parsed = Json.parse(line);
        if (!(parsed instanceof Map<?, ?> raw)) throw new IOException("Invalid fixture reply");
        var reply = stringMap(raw);
        if (!Boolean.TRUE.equals(reply.get("ok")))
            throw new IOException("Fixture refused " + request.get("cmd") + ": " + reply.get("error"));
        return reply;
    }

    private static Map<String, Object> stringMap(Map<?, ?> raw) {
        var result = new LinkedHashMap<String, Object>();
        for (var entry : raw.entrySet()) result.put(String.valueOf(entry.getKey()), entry.getValue());
        return result;
    }

    private static List<String> strings(Object raw) {
        var out = new ArrayList<String>();
        if (raw instanceof List<?> list) for (Object value : list) out.add(String.valueOf(value));
        return out;
    }

    private static String activityName(int activity) {
        return activity == KnightCombat.CHARGED ? "CHARGED" : "NORMAL";
    }

    private static double number(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? number.doubleValue() : 0;
    }

    private static int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static int integer(Map<String, Object> map, String key, int fallback) {
        Object value = map.get(key);
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static long longValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? number.longValue() : 0;
    }

    /** Monster health is published normalized, so a report shows it as a percentage. */
    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.2f%%", value * 100);
    }

    private static String slug(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private record View(Object value) {
        Sprite PO() throws Exception {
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

    /** Shared completion fields for the native shop and craft service callbacks. */
    private static class TradeDone {
        boolean done;
        String reason;

        void fail(String value) {
            reason = value;
            done = true;
        }
    }

    /** Native {@code A$a} shop callback: success has no payload, refusal carries a message key. */
    private static final class ShopTrade extends TradeDone implements com.threerings.presents.client.A.a {
        public void xP() {
            done = true;
        }

        public void aT(String value) {
            fail(value);
        }
    }

    /** Native {@code A$c} craft/unbind callback: success carries the changed item id. */
    private static final class CraftTrade extends TradeDone implements com.threerings.presents.client.A.c {
        public void bu(Object value) {
            done = true;
        }

        public void aT(String value) {
            fail(value);
        }
    }

    /** Native successful-result callback (A$c) for the forge service. */
    private static class Confirm implements com.threerings.presents.client.A.a {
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
