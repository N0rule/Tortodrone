import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;
import org.tortodrone.core.Yaml;
import org.tortodrone.resources.*;

/** Launches the stock graphical client against a disposable local combat fixture. */
public final class CheckCombatRendering {
    /** Compressed gftest charge window; the shipped weapons keep their authored timings. */
    private static final int GFTEST_CHARGE_MS = 500;

    private static final List<Process> CHILDREN = new ArrayList<>();
    private static Path scratch;

    private static Path deployment() {
        return Path.of(System.getenv().getOrDefault("TORTODRONE_DEPLOYMENT", "dist"))
                .toAbsolutePath();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException(
                    "Usage: java scripts/compat/CheckCombatRendering.java \"/path/to/Spiral Knights\" [output-dir] [--opening-tutorial-only|--tutorial-entry-only|--tutorial-only|--ready-room-only|--ready-room-mail-only|--mail-campaign-only|--ready-room-forge-only|--equipment-groups|--items-only|--arsenal-blink-only|--boxes-only|--town-dialogs-only|--dialogue-only|--training-only|--health-only|--movement-only|--playability-only|--rapid-only|--admin-tools-only|--depot-only|--hazards-only|--vortex-shield-only|--multiplayer-only|--multiplayer-world-only|--explore-only --scene=<id> [--explore-interact|--explore-exit|--explore-break|--explore-rocket|--explore-shell]|--mission-only|--manual]");
        }
        boolean campProgression = Arrays.asList(args).contains("--camp-progression-only");
        boolean campStory = campProgression || Arrays.asList(args).contains("--camp-story-only");
        boolean freshOpening = Arrays.asList(args).contains("--opening-tutorial-only");
        boolean tutorialOnly = freshOpening || Arrays.asList(args).contains("--tutorial-only");
        boolean tutorialEntryOnly = tutorialOnly || Arrays.asList(args).contains("--tutorial-entry-only");
        boolean readyRoomMailOnly = Arrays.asList(args).contains("--ready-room-mail-only");
        boolean mailCampaignOnly = Arrays.asList(args).contains("--mail-campaign-only");
        boolean readyRoomForgeOnly = Arrays.asList(args).contains("--ready-room-forge-only");
        boolean readyRoomOnly = campStory
                || readyRoomMailOnly
                || readyRoomForgeOnly
                || mailCampaignOnly
                || Arrays.asList(args).contains("--ready-room-only");
        boolean sharedWorldOnly = Arrays.asList(args).contains("--multiplayer-world-only");
        boolean multiplayerOnly = sharedWorldOnly || Arrays.asList(args).contains("--multiplayer-only");
        boolean arsenalStationOnly = Arrays.asList(args).contains("--arsenal-station-only");
        boolean arsenalBlinkOnly = arsenalStationOnly || Arrays.asList(args).contains("--arsenal-blink-only");
        boolean itemsOnly = Arrays.asList(args).contains("--items-only");
        boolean boxesOnly = Arrays.asList(args).contains("--boxes-only");
        boolean dialogueOnly = Arrays.asList(args).contains("--dialogue-only");
        boolean townDialogsOnly = Arrays.asList(args).contains("--town-dialogs-only");
        boolean vortexShieldOnly = Arrays.asList(args).contains("--vortex-shield-only");
        boolean hazardsOnly = Arrays.asList(args).contains("--hazards-only");
        boolean depotOnly = Arrays.asList(args).contains("--depot-only");
        boolean healthOnly = Arrays.asList(args).contains("--health-only");
        boolean movementOnly = Arrays.asList(args).contains("--movement-only");
        boolean playabilityOnly = Arrays.asList(args).contains("--playability-only");
        boolean rapidOnly = Arrays.asList(args).contains("--rapid-only");
        boolean adminToolsOnly = Arrays.asList(args).contains("--admin-tools-only");
        boolean equipmentGroups = Arrays.asList(args).contains("--equipment-groups");
        boolean exploreOnly = Arrays.asList(args).contains("--explore-only");
        boolean exploreInteract = Arrays.asList(args).contains("--explore-interact");
        boolean exploreExit = Arrays.asList(args).contains("--explore-exit");
        boolean exploreBreak = Arrays.asList(args).contains("--explore-break");
        boolean exploreRocket = Arrays.asList(args).contains("--explore-rocket");
        boolean exploreShell = Arrays.asList(args).contains("--explore-shell");
        boolean missionOnly = Arrays.asList(args).contains("--mission-only");
        boolean manual = Arrays.asList(args).contains("--manual");
        boolean gftestOnly = Arrays.asList(args).contains("--gftest-only");
        boolean gftestFull = Arrays.asList(args).contains("--full");
        // Skipped-charge mode: keep the shipped authored charge times so the run can compare the
        // client's configs with content and hold a real stock-timing charge.
        boolean gftestAuthoredCharge = Arrays.asList(args).contains("--gftest-authored-charge");
        String gftestOnlyCase = null;
        for (String arg : args) if (arg.startsWith("--only=")) gftestOnlyCase = arg.substring("--only=".length());
        boolean partyHudOnly = Arrays.asList(args).contains("--party-hud-only");
        boolean partyMissionOnly = Arrays.asList(args).contains("--party-mission-only");
        boolean partyLobbyInvite = Arrays.asList(args).contains("--party-lobby-invite");
        int partyBots = 5;
        int exploreScene = 0;
        for (String arg : args)
            if (arg.startsWith("--scene="))
                try {
                    exploreScene = Integer.parseInt(arg.substring("--scene=".length()));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid --scene value: " + arg);
                }
            else if (arg.startsWith("--party-bots="))
                try {
                    partyBots = Integer.parseInt(arg.substring("--party-bots=".length()));
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid --party-bots value: " + arg);
                }
        // PartyPlayers carries twenty seeded knights; the stock client draws eight portraits.
        if (partyBots < 1 || partyBots > 19) throw new IllegalArgumentException("--party-bots must be 1 to 19");
        if (exploreOnly && exploreScene <= 0) throw new IllegalArgumentException("--explore-only needs --scene=<id>");
        boolean trainingOnly = gftestOnly
                || playabilityOnly
                || rapidOnly
                || exploreOnly
                || missionOnly
                || manual
                || partyHudOnly
                || partyMissionOnly
                || tutorialEntryOnly
                || readyRoomOnly
                || equipmentGroups
                || itemsOnly
                || multiplayerOnly
                || arsenalBlinkOnly
                || boxesOnly
                || townDialogsOnly
                || dialogueOnly
                || vortexShieldOnly
                || hazardsOnly
                || depotOnly
                || healthOnly
                || movementOnly
                || Arrays.asList(args).contains("--training-only");
        String outputArgument = Arrays.stream(args)
                .skip(1)
                .filter(arg -> !arg.startsWith("--"))
                .findFirst()
                .orElse(null);
        Path project = Path.of("").toRealPath();
        Path game = Path.of(args[0]).toRealPath();
        if (!Files.isRegularFile(game.resolve("full.dat"))
                || !Files.isRegularFile(game.resolve("code/projectx-pcode.jar"))) {
            throw new IOException("Game directory must contain full.dat and code/projectx-pcode.jar");
        }
        Path deployment =
                Path.of(System.getProperty("tortodrone.deployment", deployment().toString()));
        Path jar = deployment.resolve("tortodrone.jar");
        if (!Files.isRegularFile(jar)) throw new IOException("Build first with ./gradlew build");
        Path defaults = deployment.resolve("content");
        requireMaps(defaults);

        Path output;
        if (outputArgument != null) {
            output = Path.of(outputArgument).toAbsolutePath().normalize();
            rejectUnsafeOutput(output, project, game);
            if (Files.exists(output)) throw new IOException("Output directory already exists: " + output);
            Files.createDirectories(output);
        } else {
            output = Files.createTempDirectory("tortodrone-combat-graphics-");
        }
        System.out.println("Combat rendering output: " + output);
        scratch = Files.createTempDirectory("tortodrone-combat-sandbox-");
        Thread cleanup = new Thread(ClientCheckHarness::stopChildren, "combat-render-cleanup");
        Runtime.getRuntime().addShutdownHook(cleanup);
        try {
            Path app = scratch.resolve("app");
            Files.createDirectories(app);
            Files.copy(jar, scratch.resolve("tortodrone.jar"));
            ClientCheckHarness.copyTree(defaults, scratch.resolve("content"), "defaults");
            ClientCheckHarness.copyTree(deployment.resolve("config"), scratch.resolve("config"), "config");
            Files.deleteIfExists(scratch.resolve("config/server.yml"));
            // A big party is exactly what this run measures: advertise the stock slot count
            // and let the headless players fill it in front of the real client.
            if (partyHudOnly)
                Files.writeString(
                        scratch.resolve("config/server.yml"),
                        "server-ip: 127.0.0.1\nserver-port: 0\nnews-port: 0\n" + "max-clients: 16\nparty-max-players: "
                                + (partyBots + 1) + "\nlog-mode: debug\nwebui-enabled: false\n");
            Path maps = scratch.resolve("content");
            if (dialogueOnly) {
                Path npc = maps.resolve("maps/training/advanced_training/npcs/konway.yml");
                var yaml = Yaml.read(npc);
                var dialogue = Yaml.map(yaml.get("dialogue"), "dialogue");
                var nodes = Yaml.map(dialogue.get("nodes"), "nodes");
                Yaml.map(nodes.get("part 1a"), "node").put("text", "Thanks! I'm off to explore now.");
                Files.delete(npc);
                Yaml.write(npc, yaml);
            }
            requireMaps(maps);
            if (gftestOnly && !gftestAuthoredCharge) chargeFixture(maps);
            if (arsenalBlinkOnly) arsenalBlinkFixture(maps);
            if (healthOnly) healthFixture(maps);
            if (rapidOnly) rapidFixture(maps);
            if (sharedWorldOnly) vortexShieldFixture(maps, true);
            if (hazardsOnly) hazardFixture(maps);
            if (exploreShell) shellFixture(maps);
            if (vortexShieldOnly) vortexShieldFixture(maps);
            Files.createDirectories(scratch.resolve("data"));
            Files.createDirectories(scratch.resolve("home/prefs"));
            Files.createDirectories(scratch.resolve("home/system-prefs"));
            Files.createDirectories(scratch.resolve("tmp"));
            Files.copy(game.resolve("full.dat"), app.resolve("full.dat"));

            String cp = game.resolve("code/projectx-pcode.jar") + File.pathSeparator + game.resolve("code")
                    + File.separator + "*" + File.pathSeparator + scratch.resolve("tortodrone.jar");
            Path source = project.resolve("scripts/compat/CombatRenderingCheck.java");
            if (!Files.isRegularFile(source)) throw new IOException("Missing child probe: " + source);
            var sources = new ArrayList<Path>();
            sources.add(source);
            // The gftest seed reads the catalogue plan even in other scenarios, so the plan
            // always compiles alongside the probe.
            var shared = List.of("GfTestPlan.java");
            var probeSources = gftestOnly ? List.of("GfTestProbe.java", "GfTestServer.java") : List.<String>of();
            for (String name : shared) {
                Path extra = project.resolve("scripts/compat").resolve(name);
                if (!Files.isRegularFile(extra)) throw new IOException("Missing gftest source: " + extra);
                sources.add(extra);
            }
            for (String name : probeSources) {
                Path extra = project.resolve("scripts/compat").resolve(name);
                if (!Files.isRegularFile(extra)) throw new IOException("Missing gftest source: " + extra);
                sources.add(extra);
            }
            var compile = new ArrayList<>(List.of(
                    ClientCheckHarness.executable("javac"), "--release", "25", "-cp", cp, "-d", scratch.toString()));
            sources.forEach(path -> compile.add(path.toString()));
            ClientCheckHarness.runQuiet(scratch, compile, "compile", gftestOnly ? 120 : 60, null);

            Path config = scratch.resolve("data/server.properties");
            String settings = "server-ip=127.0.0.1\nserver-port=0\nnews-port=0\nlog-mode=debug\n";
            // Admission policy for the headless-party scenarios: the stock client draws eight
            // party slots, so the fixture admits the whole party instead of stopping at four.
            if (partyHudOnly || partyMissionOnly) settings += "party-max-players=" + (partyBots + 1) + "\n";
            Files.writeString(config, settings);
            Path serverLog = output.resolve("server.log");
            Path outputDir = output.resolve("captures");
            Files.createDirectories(outputDir);
            var base = graphicsBase(game, app, scratch);
            if (manual) {
                // The owner's normal Steam launch parameters: getdown, the installed native
                // library path and crucible directory, no forced sound/vsync changes, and the
                // launcher's heap and crash flags. The sandbox keeps home/prefs/tmp disposable.
                base.remove("-Ddisable_sound=true");
                base.addAll(List.of(
                        "-Dcom.threerings.getdown=true",
                        "-Djava.library.path=" + game.resolve("native"),
                        "-Dcrucible.dir=" + game.resolve("crucible"),
                        "-Dorg.lwjgl.util.NoChecks=true",
                        "-Dsun.java2d.d3d=false",
                        "-XX:-CreateCoredumpOnCrash",
                        "-XX:+SuppressFatalErrorMessage",
                        "-Xms512M",
                        "-Xmx1024M"));
            }
            var seed = new ArrayList<>(base);
            seed.addAll(List.of(
                    "CombatRenderingCheck",
                    gftestOnly
                            ? "--seed-gftest"
                            : partyHudOnly || partyMissionOnly
                                    ? "--seed-party-hud"
                                    : mailCampaignOnly
                                            ? "--seed-mail"
                                            : campStory
                                                    ? "--seed-camp"
                                                    : freshOpening
                                                            ? "--seed-opening"
                                                            : equipmentGroups
                                                                    ? "--seed-equipment"
                                                                    : itemsOnly
                                                                            ? "--seed-items"
                                                                            : multiplayerOnly
                                                                                    ? "--seed-multiplayer"
                                                                                    : boxesOnly
                                                                                            ? "--seed-boxes"
                                                                                            : depotOnly
                                                                                                    ? "--seed-depot"
                                                                                                    : readyRoomForgeOnly
                                                                                                            ? "--seed-forge"
                                                                                                            : missionOnly
                                                                                                                    ? "--seed-mission"
                                                                                                                    : rapidOnly
                                                                                                                            ? "--seed-rapid"
                                                                                                                            : adminToolsOnly
                                                                                                                                    ? "--seed-admin"
                                                                                                                                    : "--seed",
                    scratch.resolve("data").toString()));
            if (manual) seed.set(seed.size() - 2, "--seed-manual");
            var seedCommand = new ArrayList<>(seed);
            if (gftestOnly) seedCommand.add(defaults.toAbsolutePath().toString());
            ClientCheckHarness.runQuiet(
                    scratch,
                    seedCommand,
                    "seed",
                    gftestOnly ? 240 : manual ? 120 : partyHudOnly || partyMissionOnly ? 240 : 45,
                    scratch);
            if (manual) writeManualPrefs(scratch);

            // Log GC stops beside the session: a multi-hundred-millisecond pause shows up as a
            // scene tick tail and would otherwise be mistaken for simulation work.
            // The party players are in-process WorldSessions, like the socket tests: the server
            // process itself owns them, so no extra client windows or display are needed.
            Path partyFixture = scratch.resolve("party-players");
            if (partyHudOnly || partyMissionOnly) {
                Files.createDirectories(partyFixture);
                ClientCheckHarness.runQuiet(
                        scratch,
                        List.of(
                                ClientCheckHarness.executable("javac"),
                                "-d",
                                partyFixture.toString(),
                                "-cp",
                                scratch.resolve("tortodrone.jar").toString(),
                                project.resolve("scripts/compat/PartyPlayers.java")
                                        .toString()),
                        "party-players-compile",
                        120,
                        scratch);
            }
            var serverCommand = new ArrayList<String>();
            serverCommand.add(ClientCheckHarness.executable("java"));
            serverCommand.add("-Xlog:gc*:file=" + output.resolve("gc.log") + ":time,uptime,level,tags");
            // Run the documented low-pause startup so client-visible tests do not measure G1
            // mixed pauses instead of gameplay.
            serverCommand.add("-XX:+UseZGC");
            Path gftestControl = scratch.resolve("gftest.port");
            if (gftestOnly) {
                Files.deleteIfExists(gftestControl);
                serverCommand.add("-Dtortodrone.storage.schema="
                        + org.tortodrone.storage.StorageConfig.forDirectory(scratch.resolve("data"))
                                .schema());
                serverCommand.add("-cp");
                serverCommand.add(scratch.resolve("tortodrone.jar") + File.pathSeparator + scratch);
                serverCommand.add("org.tortodrone.world.GfTestServer");
                serverCommand.add(scratch.resolve("data").toString());
                serverCommand.add(gftestControl.toString());
            } else if (partyHudOnly || partyMissionOnly) {
                serverCommand.add("-cp");
                serverCommand.add(scratch.resolve("tortodrone.jar") + File.pathSeparator + partyFixture);
                serverCommand.add("org.tortodrone.server.network.PartyPlayers");
                serverCommand.add(Integer.toString(partyBots));
                serverCommand.add(outputDir.toString());
                serverCommand.add(scratch.resolve("data").toString());
                if (partyMissionOnly) serverCommand.add("--party-mission");
            } else {
                serverCommand.add("-Dtortodrone.storage.schema="
                        + org.tortodrone.storage.StorageConfig.forDirectory(scratch.resolve("data"))
                                .schema());
                serverCommand.add("-jar");
                serverCommand.add(scratch.resolve("tortodrone.jar").toString());
                serverCommand.add("--nogui");
                serverCommand.add("--skip-client-assets");
            }
            Process server = ClientCheckHarness.start(scratch, serverCommand, serverLog, scratch);
            server.getOutputStream().close();
            String port = ClientCheckHarness.ready(server, serverLog, Duration.ofSeconds(120));
            if (manual) serverConsole(scratch, serverLog);
            Path publicKey = scratch.resolve("data/keys/public.txt");
            long keyDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.isRegularFile(publicKey) && System.nanoTime() < keyDeadline) Thread.sleep(50);
            if (!Files.isRegularFile(publicKey))
                throw new IOException(
                        "Server did not create disposable public key:\n" + ClientCheckHarness.tail(serverLog));

            // TORTODRONE_GFX_LAG=<stallMillis>:<intervalMillis>[:<startDelayMillis>] inserts a
            // loopback stall proxy between the client and the disposable server so a scenario can
            // observe stock behavior across real lag spikes. Unset keeps a direct localhost link.
            String endpoint = lagProxy(port);

            Path peerOutput = outputDir.resolve("peer"),
                    peerHome = scratch.resolve("peer-home"),
                    peerTemp = scratch.resolve("peer-tmp");
            Files.createDirectories(peerOutput);
            Files.createDirectories(peerHome.resolve("prefs"));
            Files.createDirectories(peerHome.resolve("system-prefs"));
            Files.createDirectories(peerTemp);
            var peerCommand = new ArrayList<>(base);
            peerCommand.replaceAll(arg -> arg.startsWith("-Duser.home=")
                    ? "-Duser.home=" + peerHome
                    : arg.startsWith("-Djava.util.prefs.userRoot=")
                            ? "-Djava.util.prefs.userRoot=" + peerHome.resolve("prefs")
                            : arg.startsWith("-Djava.util.prefs.systemRoot=")
                                    ? "-Djava.util.prefs.systemRoot=" + peerHome.resolve("system-prefs")
                                    : arg.startsWith("-Djava.io.tmpdir=") ? "-Djava.io.tmpdir=" + peerTemp : arg);
            peerCommand.addAll(
                    List.of("CombatRenderingCheck", "--peer", endpoint, publicKey.toString(), peerOutput.toString()));
            if (multiplayerOnly) peerCommand.add(sharedWorldOnly ? "--multiplayer-world-only" : "--multiplayer-only");
            if (equipmentGroups) peerCommand.add("--equipment-groups");
            Path peerLog = output.resolve("peer-client.log");
            Process peer = gftestOnly
                    ? null
                    : tutorialEntryOnly
                                    || readyRoomOnly
                                    || itemsOnly
                                    || arsenalBlinkOnly
                                    || boxesOnly
                                    || townDialogsOnly
                                    || dialogueOnly
                                    || vortexShieldOnly
                                    || hazardsOnly
                                    || depotOnly
                                    || healthOnly
                                    || movementOnly
                                    || playabilityOnly
                                    || rapidOnly
                                    || adminToolsOnly
                                    || exploreOnly
                                    || missionOnly
                                    || partyHudOnly
                                    || partyMissionOnly
                                    || manual
                            ? null
                            : ClientCheckHarness.start(scratch, peerCommand, peerLog, scratch);
            long peerDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            while (peer != null
                    && peer.isAlive()
                    && !Files.isRegularFile(peerOutput.resolve("peer-ready"))
                    && System.nanoTime() < peerDeadline) Thread.sleep(50);
            if (peer != null && (!peer.isAlive() || !Files.isRegularFile(peerOutput.resolve("peer-ready"))))
                throw new IOException("Graphical peer did not become ready:\n" + ClientCheckHarness.tail(peerLog));

            var graphical = new ArrayList<>(base);
            graphical.addAll(List.of("CombatRenderingCheck", endpoint, publicKey.toString(), outputDir.toString()));
            if (gftestOnly) {
                graphical.clear();
                graphical.addAll(base);
                if (!gftestAuthoredCharge) graphical.add("-Dtortodrone.gftest.charge-ms=" + GFTEST_CHARGE_MS);
                graphical.addAll(List.of(
                        "GfTestProbe", endpoint, publicKey.toString(), outputDir.toString(), gftestControl.toString()));
                graphical.add("--content=" + defaults.toAbsolutePath());
                if (gftestAuthoredCharge) graphical.add("--authored-charge");
                if (gftestFull) graphical.add("--full");
                if (gftestOnlyCase != null) graphical.add("--only=" + gftestOnlyCase);
            } else if (partyHudOnly) graphical.addAll(List.of("--party-hud-only", "--party-bots=" + partyBots));
            else if (partyMissionOnly) graphical.addAll(List.of("--party-mission-only", "--party-bots=" + partyBots));
            if (partyLobbyInvite) graphical.add("--party-lobby-invite");
            else if (exploreOnly) {
                graphical.addAll(List.of("--explore-only", "--scene=" + exploreScene));
                if (exploreInteract) graphical.add("--explore-interact");
                if (exploreExit) graphical.add("--explore-exit");
                if (exploreBreak) graphical.add("--explore-break");
                if (exploreRocket) graphical.add("--explore-rocket");
                if (exploreShell) graphical.add("--explore-shell");
            } else if (manual) graphical.add("--manual");
            else if (rapidOnly) graphical.add("--rapid-only");
            else if (adminToolsOnly) graphical.add("--admin-tools-only");
            else if (trainingOnly)
                graphical.add(
                        campProgression
                                ? "--camp-progression-only"
                                : campStory
                                        ? "--camp-story-only"
                                        : freshOpening
                                                ? "--opening-tutorial-only"
                                                : tutorialOnly
                                                        ? "--tutorial-only"
                                                        : tutorialEntryOnly
                                                                ? "--tutorial-entry-only"
                                                                : mailCampaignOnly
                                                                        ? "--mail-campaign-only"
                                                                        : readyRoomMailOnly
                                                                                ? "--ready-room-mail-only"
                                                                                : readyRoomForgeOnly
                                                                                        ? "--ready-room-forge-only"
                                                                                        : readyRoomOnly
                                                                                                ? "--ready-room-only"
                                                                                                : equipmentGroups
                                                                                                        ? "--equipment-groups"
                                                                                                        : itemsOnly
                                                                                                                ? "--items-only"
                                                                                                                : sharedWorldOnly
                                                                                                                        ? "--multiplayer-world-only"
                                                                                                                        : multiplayerOnly
                                                                                                                                ? "--multiplayer-only"
                                                                                                                                : arsenalBlinkOnly
                                                                                                                                        ? (arsenalStationOnly
                                                                                                                                                ? "--arsenal-station-only"
                                                                                                                                                : "--arsenal-blink-only")
                                                                                                                                        : boxesOnly
                                                                                                                                                ? "--boxes-only"
                                                                                                                                                : townDialogsOnly
                                                                                                                                                        ? "--town-dialogs-only"
                                                                                                                                                        : dialogueOnly
                                                                                                                                                                ? "--dialogue-only"
                                                                                                                                                                : vortexShieldOnly
                                                                                                                                                                        ? "--vortex-shield-only"
                                                                                                                                                                        : hazardsOnly
                                                                                                                                                                                ? "--hazards-only"
                                                                                                                                                                                : depotOnly
                                                                                                                                                                                        ? "--depot-only"
                                                                                                                                                                                        : healthOnly
                                                                                                                                                                                                ? "--health-only"
                                                                                                                                                                                                : playabilityOnly
                                                                                                                                                                                                        ? "--playability-only"
                                                                                                                                                                                                        : movementOnly
                                                                                                                                                                                                                ? "--movement-only"
                                                                                                                                                                                                                : missionOnly
                                                                                                                                                                                                                        ? "--mission-only"
                                                                                                                                                                                                                        : "--training-only");
            Path clientLog = output.resolve("client.log");
            Process client = ClientCheckHarness.start(scratch, graphical, clientLog, scratch);
            if (partyHudOnly || partyMissionOnly) {
                // The headless players started with the server. Wait for every one to reach
                // Haven before the leader starts inviting.
                long guestDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(300);
                for (int i = 1; i <= partyBots; i++) {
                    Path ready = outputDir.resolve("guest-" + i + "/guest-ready");
                    while (!Files.isRegularFile(ready) && System.nanoTime() < guestDeadline) {
                        if (!server.isAlive())
                            throw new IOException("Disposable server exited before all players were in town:\n"
                                    + ClientCheckHarness.tail(serverLog));
                        Thread.sleep(100);
                    }
                    if (!Files.isRegularFile(ready))
                        throw new IOException("Headless party player " + i + " never reached town:\n"
                                + ClientCheckHarness.tail(serverLog));
                }
                System.out.println("Headless party players in town: " + partyBots);
            }
            if (multiplayerOnly && !sharedWorldOnly) {
                long mpDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
                while (peer.isAlive() && client.isAlive() && System.nanoTime() < mpDeadline) Thread.sleep(50);
                if (peer.isAlive()
                        || peer.exitValue() != 0
                        || !Files.isRegularFile(outputDir.resolve("mp-disconnected")))
                    throw new IOException("Multiplayer failed: " + ClientCheckHarness.tail(peerLog) + "\nPrimary: "
                            + ClientCheckHarness.tail(clientLog));
                peerLog = output.resolve("peer-reconnect.log");
                peer = ClientCheckHarness.start(scratch, peerCommand, peerLog, scratch);
            }
            if (manual) {
                System.out.println("MANUAL: disposable server on 127.0.0.1:" + port
                        + "; the client auto-logs in as LanPlayer/Town-Knight");
                System.out.println("MANUAL: close the game window to end the session");
                client.waitFor();
                System.out.println("MANUAL: session ended; logs and screenshots retained at " + output);
                return;
            }
            if (!client.waitFor(
                    gftestOnly
                            ? (gftestFull ? 2600 : 1000)
                            : partyHudOnly
                                    ? 1500
                                    : exploreOnly
                                            ? (exploreInteract || exploreExit
                                                    ? 300
                                                    : exploreBreak || exploreRocket || exploreShell ? 180 : 120)
                                            : playabilityOnly
                                                    ? 240
                                                    : rapidOnly
                                                            ? 180
                                                            : tutorialOnly
                                                                    ? 1500
                                                                    : tutorialEntryOnly || readyRoomOnly
                                                                            ? 100
                                                                            : trainingOnly ? 440 : 400,
                    TimeUnit.SECONDS)) {
                throw new IOException("Graphical combat probe timed out:\n" + ClientCheckHarness.tail(clientLog)
                        + "\nServer:\n" + ClientCheckHarness.tail(serverLog));
            }
            String log = Files.readString(clientLog);
            if ((itemsOnly || readyRoomOnly || playabilityOnly || rapidOnly)
                    && (log.contains("NullPointerException") || log.contains("ClassCastException")))
                throw new IOException("Native controller error: " + ClientCheckHarness.tail(clientLog));
            if (client.exitValue() != 0 || !log.lines().anyMatch(line -> line.startsWith("PASS:"))) {
                throw new IOException("Graphical combat probe did not pass (exit " + client.exitValue() + "):\n"
                        + ClientCheckHarness.tail(clientLog) + "\nServer:\n" + ClientCheckHarness.tail(serverLog));
            }
            // A playability run also proves the server survives the whole loop, not just login.
            if ((playabilityOnly || rapidOnly || gftestOnly) && !server.isAlive())
                throw new IOException(
                        "Disposable server exited during the playability run:\n" + ClientCheckHarness.tail(serverLog));
            if (readyRoomMailOnly
                    && Files.readString(serverLog)
                            .lines()
                            .noneMatch(line -> line.contains("service=UplinkMarshaller; method=6;")))
                throw new IOException(
                        "Ready Room mail window passed without the stock mail headers request reaching the server:\n"
                                + ClientCheckHarness.tail(serverLog));
            if (readyRoomForgeOnly
                    && Files.readString(serverLog)
                            .lines()
                            .noneMatch(line -> line.contains("service=ItemMarshaller; method=8;")))
                throw new IOException(
                        "Ready Room forge window passed without the stock forge request reaching the server:\n"
                                + ClientCheckHarness.tail(serverLog));
            if (freshOpening || campStory) {
                var reconnect = new ArrayList<>(base);
                Path captures = outputDir.resolve("reconnect");
                Files.createDirectories(captures);
                reconnect.addAll(List.of(
                        "CombatRenderingCheck",
                        endpoint,
                        publicKey.toString(),
                        captures.toString(),
                        campProgression
                                ? "--camp-progression-return-only"
                                : campStory ? "--camp-story-return-only" : "--opening-return-only"));
                Path reconnectLog = output.resolve("reconnect.log");
                Process resumed = ClientCheckHarness.start(scratch, reconnect, reconnectLog, scratch);
                if (!resumed.waitFor(100, TimeUnit.SECONDS)
                        || resumed.exitValue() != 0
                        || !Files.readString(reconnectLog).lines().anyMatch(l -> l.startsWith("PASS:")))
                    throw new IOException("Opening reconnect failed: " + ClientCheckHarness.tail(reconnectLog));
            }
            if (peer != null
                    && (!peer.waitFor(15, TimeUnit.SECONDS)
                            || peer.exitValue() != 0
                            || !Files.readString(peerLog).lines().anyMatch(line -> line.startsWith("PASS:"))))
                throw new IOException("Graphical peer did not pass:\n" + ClientCheckHarness.tail(peerLog));
            if (multiplayerOnly || equipmentGroups)
                for (Path nativeLog : List.of(clientLog, output.resolve("peer-client.log"), peerLog)) {
                    String nativeText = Files.readString(nativeLog);
                    if (nativeText.contains("NullPointerException") || nativeText.contains("ClassCastException"))
                        throw new IOException(
                                "Native multiplayer HUD/controller error: " + ClientCheckHarness.tail(nativeLog));
                }
            if (gftestOnly && !Files.isRegularFile(outputDir.resolve("report.json")))
                throw new IOException("gftest did not write report.json: " + ClientCheckHarness.tail(clientLog));
            System.out.println(log.lines()
                    .filter(line -> line.startsWith("PASS:"))
                    .findFirst()
                    .orElseThrow());
            System.out.println("Combat screenshots and logs retained at " + output);
        } finally {
            ClientCheckHarness.stopChildren();
            try {
                Runtime.getRuntime().removeShutdownHook(cleanup);
            } catch (IllegalStateException shuttingDown) {
                /* The registered hook is already stopping the children. */
            }
            ClientCheckHarness.deleteTree(scratch);
        }
    }

    private static void writeManualPrefs(Path sandbox) throws IOException {
        // The client reads its control scheme from the disposable Java preference root.
        Path prefs = sandbox.resolve("home/prefs/.java/.userPrefs/projectx/prefs.xml");
        Files.createDirectories(prefs.getParent());
        Files.writeString(
                prefs,
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n"
                        + "<!DOCTYPE map SYSTEM \"http://java.sun.com/dtd/preferences.dtd\">\n"
                        + "<map MAP_XML_VERSION=\"1.0\">\n"
                        + "  <entry key=\"control_scheme\" value=\"WASD_MOVE\"/>\n"
                        + "</map>\n");
        System.out.println("MANUAL: control scheme WASD_MOVE");
    }

    /**
     * Mirror the disposable server's output in a terminal window for the owner's manual session.
     * The server stays a child of this process, so its console is still the harness's stdin and
     * the window only follows the log; it closes with the session.
     */
    private static void serverConsole(Path scratch, Path log) throws IOException {
        String title = "Tortodrone disposable server";
        var follow = List.of("tail", "-n", "+1", "-F", log.toString());
        var command = new ArrayList<String>();
        String configured = System.getenv("TORTODRONE_MANUAL_TERMINAL");
        if (configured != null && !configured.isBlank())
            command.addAll(List.of(configured.trim().split("\\s+")));
        else if (onPath("alacritty")) command.addAll(List.of("alacritty", "-t", title, "-e"));
        else if (onPath("foot")) command.addAll(List.of("foot", "-T", title, "-e"));
        else if (onPath("kitty")) command.addAll(List.of("kitty", "-T", title, "-e"));
        else if (onPath("xterm")) command.addAll(List.of("xterm", "-T", title, "-e"));
        if (command.isEmpty()) {
            System.out.println(
                    "MANUAL: no terminal emulator found (set TORTODRONE_MANUAL_TERMINAL); server log " + log);
            return;
        }
        int terminal = command.size();
        command.addAll(follow);
        ClientCheckHarness.start(scratch, command, scratch.resolve("console.log"), scratch);
        System.out.println("MANUAL: server console in " + String.join(" ", command.subList(0, terminal)));
    }

    /** Whether {@code name} resolves to an executable on this process's PATH. */
    private static boolean onPath(String name) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String directory : path.split(File.pathSeparator))
            if (!directory.isEmpty() && Files.isExecutable(Path.of(directory, name))) return true;
        return false;
    }

    /** The client's own launch, prefixed by the owner's {@code sk-nopad} wrapper for every run. */
    private static List<String> graphicsBase(Path game, Path app, Path sandbox) {
        var base = new ArrayList<>(List.of(
                ClientCheckHarness.executable("java"),
                "--enable-native-access=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "-Ddisable_sound=true",
                "-Dno_unpack_resources=true",
                "-Dresource_dir=" + game.resolve("rsrc/"),
                "-Duser.home=" + sandbox.resolve("home"),
                "-Djava.util.prefs.userRoot=" + sandbox.resolve("home/prefs"),
                "-Djava.util.prefs.systemRoot=" + sandbox.resolve("home/system-prefs"),
                "-Djava.io.tmpdir=" + sandbox.resolve("tmp"),
                "-Dappdir=" + app,
                "-cp",
                sandbox + File.pathSeparator + game.resolve("code/projectx-pcode.jar") + File.pathSeparator
                        + game.resolve("code") + File.separator + "*" + File.pathSeparator
                        + sandbox.resolve("tortodrone.jar")));
        // Opt-in JFR profile for attributing a client freeze outside the probe's own work.
        String jfr = System.getenv("TORTODRONE_GFX_JFR");
        if (jfr != null) base.add("-XX:StartFlightRecording=filename=" + jfr + ",settings=profile,dumponexit=true");
        // The owner's Steam launch option is "sk-nopad %command%": the wrapper hides the evdev
        // devices GLFW would mistake for controllers and re-execs the client, so a hand-driven
        // session and an automated run see the same input devices.
        Path wrapper = Path.of(
                System.getenv().getOrDefault("SK_NOPAD", System.getProperty("user.home") + "/.local/bin/sk-nopad"));
        if (Files.isExecutable(wrapper)) {
            base.add(0, wrapper.toString());
            System.out.println("LAUNCH: client wrapper " + wrapper);
        } else System.out.println("LAUNCH: client wrapper missing at " + wrapper + "; starting the client directly");
        return base;
    }

    private static void requireMaps(Path maps) throws IOException {
        for (String path : List.of(
                "town/haven",
                "town/arcade",
                "town/bazaar",
                "town/garrison",
                "training/advanced_training",
                "test/combat_lab",
                "level/laboratory",
                "level/hall_of_heroes")) {
            if (!Files.isDirectory(maps.resolve("maps").resolve(path)))
                throw new IOException(
                        "Missing prepared scene map " + maps.resolve("maps").resolve(path));
        }
    }

    /**
     * gftest drives every weapon's charged graph, but the stock authored charge times run
     * 1.0-3.0 s each, which spends minutes of the run holding a button. The disposable
     * sandbox compresses the base charge time: the probe still presses through real input
     * and the server still authorizes the stock CHARGED graph, only the wait is short.
     * Shipped content keeps its authored timings, and every other scenario is unaffected.
     */
    private static void chargeFixture(Path content) throws Exception {
        Path file = content.resolve("items/weapons.yml");
        String text = Files.readString(file);
        String compact = text.replaceAll("(fullChargeAfterMs:)\\s*\\d+", "$1 " + GFTEST_CHARGE_MS);
        if (compact.equals(text)) throw new IOException("weapons.yml has no authored charge time to compress");
        Files.writeString(file, compact);
    }

    /** Fixture placements are edited through the same map-local YAML as administrator content. */
    private static void hazardFixture(Path content) throws Exception {
        relocate(content, "hazards");
    }

    private static void arsenalBlinkFixture(Path content) throws Exception {
        Path map = content.resolve("maps/training/advanced_training"), file = map.resolve("actors.yml");
        var prepared = MapYaml.prepare(map, content.resolve("shared"));
        var yaml = Yaml.read(file);
        var actors = Yaml.map(yaml.get("actors"), "actors");
        float x = Float.parseFloat(prepared.descriptor().getProperty("spawn-x")),
                y = Float.parseFloat(prepared.descriptor().getProperty("spawn-y"));
        var bindings = Yaml.map(Json.parseCatalog(Files.readString(map.resolve("native/bindings.json"))), "bindings");
        inheritFixtureActors(bindings, actors);
        var originals = Yaml.map(bindings.get("actors"), "actors");
        for (var actor : actors.entrySet()) {
            var original = Yaml.map(originals.get(actor.getKey()), "binding");
            var editable = Yaml.map(actor.getValue(), "actor");
            if ("1955".equals(original.get("source-key"))) {
                editable.put("x", x + 2.65f);
                editable.put("y", y + 1.95f);
            }
            if (((String) original.getOrDefault("config", "")).endsWith("/Floor/Fire")) {
                editable.put("x", x);
                editable.put("y", y);
            }
        }
        Files.delete(file);
        Yaml.write(file, yaml);
    }

    /**
     * The Ancient Generator's Bomb Shell pad sits 67 units down the floor, past a walk the probe's
     * point-collision router cannot solve; the disposable copy moves the pad beside the arrival
     * point so the shell's own throw and landing can be watched. No shipped content changes.
     */
    private static void shellFixture(Path content) throws Exception {
        Path map = content.resolve("maps/level/ancient_generator"), file = map.resolve("actors.yml");
        var prepared = MapYaml.prepare(map, content.resolve("shared"));
        var yaml = Yaml.read(file);
        var actors = Yaml.map(yaml.get("actors"), "actors");
        float x = Float.parseFloat(prepared.descriptor().getProperty("spawn-x")),
                y = Float.parseFloat(prepared.descriptor().getProperty("spawn-y"));
        var pad = Yaml.map(actors.get("dynamic_misc_respawn_pad_3175_0"), "pad");
        pad.put("x", x + 3);
        pad.put("y", y + 2);
        Files.delete(file);
        Yaml.write(file, yaml);
    }

    private static void healthFixture(Path content) throws Exception {
        relocate(content, "health");
    }

    /**
     * The rapid smoke needs one native Training Cube a short walk north of the spawn, so it can
     * provoke a real shield bump without the long scenario routes. The entrance stays authored.
     */
    private static void rapidFixture(Path content) throws Exception {
        Path map = content.resolve("maps/training/advanced_training"),
                actorsFile = map.resolve("actors.yml"),
                bindingsFile = map.resolve("native/bindings.json");
        var prepared = MapYaml.prepare(map, content.resolve("shared"));
        var props = prepared.content();
        String prefix = Arrays.stream(props.getProperty("entries").split(","))
                .map(id -> "entry." + id + ".child.")
                .filter(key -> props.getProperty(key + "kind", "").equals("Monster"))
                .findFirst()
                .orElseThrow();
        var yaml = Yaml.read(actorsFile);
        var actors = Yaml.map(yaml.get("actors"), "actors");
        var bindings = Yaml.map(Json.parseCatalog(Files.readString(bindingsFile)), "bindings");
        inheritFixtureActors(bindings, actors);
        bindings.remove("actorDefaults");
        bindings.remove("actorOrder");
        bindings.remove("actorAliases");
        var fixedActors = Yaml.map(bindings.get("actors"), "actors");
        var fields = Yaml.map(bindings.get("actorFields"), "actor fields");
        var types = Yaml.map(bindings.get("actorTypes"), "actor types");
        float x = Float.parseFloat(prepared.descriptor().getProperty("spawn-x"));
        float y = Float.parseFloat(prepared.descriptor().getProperty("spawn-y")) + 4.5f;
        String id = "rapid_cube";
        var fixed = new LinkedHashMap<String, Object>();
        var editable = new LinkedHashMap<String, Object>();
        var schema = new LinkedHashMap<String, Object>();
        for (String key : props.stringPropertyNames())
            if (key.startsWith(prefix)) {
                String name = key.substring(prefix.length()), value = props.getProperty(key);
                if (name.equals("config")
                        || name.equals("kind")
                        || name.equals("native-type")
                        || name.startsWith("config.")
                        || value.startsWith("{")
                        || value.startsWith("[")) fixed.put(name, value);
                else if (name.equals("rotation")) editable.put("facing", Math.toDegrees(Float.parseFloat(value)));
                else {
                    Object scalar = value;
                    if (value.equals("true") || value.equals("false")) scalar = Boolean.parseBoolean(value);
                    else
                        try {
                            scalar = new java.math.BigDecimal(value);
                        } catch (NumberFormatException text) {
                        }
                    editable.put(name, scalar);
                }
            }
        fixed.put("source-key", id);
        editable.put("x", x);
        editable.put("y", y);
        editable.put("facing", 180);
        editable.put("health", 10000);
        editable.put("acquire-distance", 0);
        editable.forEach((key, value) ->
                schema.put(key, value instanceof Number ? "number" : value instanceof Boolean ? "boolean" : "text"));
        fixedActors.put(id, fixed);
        actors.put(id, editable);
        fields.put(id, new ArrayList<>(editable.keySet()));
        types.put(id, schema);
        Files.delete(actorsFile);
        Yaml.write(actorsFile, yaml);
        Files.writeString(bindingsFile, Json.stringify(bindings));
        Path metadata = map.resolve("native/metadata.properties");
        var descriptor = new Properties();
        descriptor.putAll(properties(metadata));
        descriptor.setProperty("sha256.bindings.json", ContentFiles.digest(bindingsFile));
        save(metadata, descriptor);
    }

    private static void relocate(Path content, String kind) throws Exception {
        Path map = content.resolve("maps/training/advanced_training"), file = map.resolve("actors.yml");
        var prepared = MapYaml.prepare(map, content.resolve("shared"));
        var yaml = Yaml.read(file);
        var actors = Yaml.map(yaml.get("actors"), "actors");
        float x = Float.parseFloat(prepared.descriptor().getProperty("spawn-x")),
                y = Float.parseFloat(prepared.descriptor().getProperty("spawn-y"));
        int pot = 0;
        boolean pad = false, capsule = false;
        var bindings = Yaml.map(Json.parseCatalog(Files.readString(map.resolve("native/bindings.json"))), "bindings");
        var nativeActors = Yaml.map(bindings.get("actors"), "actors");
        inheritFixtureActors(bindings, actors);
        for (var actor : actors.entrySet()) {
            var fixed = Yaml.map(nativeActors.get(actor.getKey()), "binding");
            var value = Yaml.map(actor.getValue(), "actor");
            String config = (String) fixed.get("config");
            if (kind.equals("hazards")
                    && (fixed.getOrDefault("child.config", "").equals("Dynamic/Lift Objects/Fire Pot")
                            || fixed.getOrDefault("child.config", "").equals("Dynamic/Lift Objects/Oil Pot"))) {
                value.put("x", x + (pot++ == 0 ? -.8f : .8f));
                value.put("y", y + 1);
            }
            if (kind.equals("health") && (config.endsWith("/Floor/Fire") || config.endsWith("/Floor/Shock"))) {
                value.put("x", x);
                value.put("y", y + 3);
            } else if (kind.equals("health") && !pad && config.endsWith("/Heal Pad")) {
                value.put("x", x);
                value.put("y", y + 1);
                pad = true;
            }
            // Keep a replacement pickup from changing the inventory assertion
            // while the isolated client waits for its scene-entry crossfade.
            if (kind.equals("health")
                    && !capsule
                    && fixed.getOrDefault("child.config", "").equals("Item/Pickups/Capsule/Health Capsule")) {
                value.put("x", x);
                value.put("y", y);
                value.put("delay", 60000);
                capsule = true;
            }
        }
        if (kind.equals("hazards") && pot != 2) throw new IOException("Expected original Fire and Oil Pot pads");
        Files.delete(file);
        Yaml.write(file, yaml);
    }

    private static void vortexShieldFixture(Path content) throws Exception {
        vortexShieldFixture(content, false);
    }

    private static void vortexShieldFixture(Path content, boolean multiplayer) throws Exception {
        Path map = content.resolve("maps/training/advanced_training"),
                file = map.resolve("actors.yml"),
                bindingFile = map.resolve("native/bindings.json");
        var prepared = MapYaml.prepare(map, content.resolve("shared"));
        var props = prepared.content();
        String prefix = Arrays.stream(props.getProperty("entries").split(","))
                .map(id -> "entry." + id + ".child.")
                .filter(key -> props.getProperty(key + "kind", "").equals("Monster"))
                .findFirst()
                .orElseThrow();
        var yaml = Yaml.read(file);
        var actors = Yaml.map(yaml.get("actors"), "actors");
        var bindings = Yaml.map(Json.parseCatalog(Files.readString(bindingFile)), "bindings");
        inheritFixtureActors(bindings, actors);
        bindings.remove("actorDefaults");
        bindings.remove("actorOrder");
        bindings.remove("actorAliases");
        var fixedActors = Yaml.map(bindings.get("actors"), "actors");
        var fields = Yaml.map(bindings.get("actorFields"), "actor fields");
        var types = Yaml.map(bindings.get("actorTypes"), "actor types");
        // The authored entrance pad sits inside a monster-blocked collision zone (static
        // flag 64), so a pull staged there can never move a monster and false-fails. Stage
        // the fixture on the open arena floor south of the platform, where trainers stand.
        float x = -17, y = 0;
        for (int i = 0; i < (multiplayer ? 1 : 2); i++) {
            String id = "vortex_shield_" + i;
            var fixed = new LinkedHashMap<String, Object>();
            var editable = new LinkedHashMap<String, Object>();
            var schema = new LinkedHashMap<String, Object>();
            for (String key : props.stringPropertyNames())
                if (key.startsWith(prefix)) {
                    String name = key.substring(prefix.length()), value = props.getProperty(key);
                    if (name.equals("config")
                            || name.equals("kind")
                            || name.equals("native-type")
                            || name.startsWith("config.")
                            || value.startsWith("{")
                            || value.startsWith("[")) fixed.put(name, value);
                    else if (name.equals("rotation")) editable.put("facing", Math.toDegrees(Float.parseFloat(value)));
                    else {
                        Object scalar = value;
                        if (value.equals("true") || value.equals("false")) scalar = Boolean.parseBoolean(value);
                        else
                            try {
                                scalar = new java.math.BigDecimal(value);
                            } catch (NumberFormatException text) {
                            }
                        editable.put(name, scalar);
                    }
                }
            fixed.put("source-key", "vortex-shield-" + i);
            editable.put("x", x);
            editable.put("y", y + (multiplayer ? 2.3f : i == 0 ? -1.2f : 2.3f));
            editable.put("facing", 0);
            editable.put("health", multiplayer ? 1000 : 10000);
            editable.put("acquire-distance", 0);
            editable.forEach((key, value) -> schema.put(
                    key, value instanceof Number ? "number" : value instanceof Boolean ? "boolean" : "text"));
            fixedActors.put(id, fixed);
            actors.put(id, editable);
            fields.put(id, new ArrayList<>(editable.keySet()));
            types.put(id, schema);
        }
        Files.delete(file);
        Yaml.write(file, yaml);
        Files.writeString(bindingFile, Json.stringify(bindings));
        Path metadata = map.resolve("native/metadata.properties");
        var descriptor = new Properties();
        descriptor.putAll(properties(metadata));
        descriptor.setProperty("sha256.bindings.json", ContentFiles.digest(bindingFile));
        save(metadata, descriptor);
        Path portals = map.resolve("portals.yml");
        var p = Yaml.read(portals);
        String spawn = Yaml.text(Yaml.read(map.resolve("map.yml")).get("defaultSpawn"), "default spawn");
        var entrance = Yaml.map(Yaml.map(p.get("entrances"), "entrances").get(spawn), "entrance");
        entrance.put("x", x);
        entrance.put("y", y);
        Files.delete(portals);
        Yaml.write(portals, p);
    }

    private static void inheritFixtureActors(Map<String, Object> bindings, Map<String, Object> actors)
            throws IOException {
        var defaults = Yaml.map(bindings.getOrDefault("actorDefaults", Map.of()), "actor defaults");
        if (defaults.isEmpty()) return;
        var full = new LinkedHashMap<String, Object>();
        for (Object raw : Yaml.list(bindings.get("actorOrder"), "actor order")) {
            String id = Yaml.text(raw, "actor ID");
            var row = new LinkedHashMap<>(Yaml.map(defaults.get(id), "actor default"));
            if (actors.containsKey(id)) row.putAll(Yaml.map(actors.get(id), "actor override"));
            full.put(id, row);
        }
        actors.clear();
        actors.putAll(full);
    }

    private static Properties properties(Path file) throws IOException {
        var values = new Properties();
        try (var in = Files.newInputStream(file)) {
            values.load(in);
        }
        return values;
    }

    private static void save(Path file, Properties values) throws IOException {
        try (var out = Files.newOutputStream(file)) {
            values.store(out, "Disposable health HUD fixture");
        }
    }

    private static String digest(Path path) throws Exception {
        var hash = java.security.MessageDigest.getInstance("SHA-256");
        if (Files.isDirectory(path)) {
            try (var files = Files.walk(path)) {
                for (Path file : files.filter(Files::isRegularFile)
                        .sorted(Comparator.comparing(
                                p -> path.relativize(p).toString().replace('\\', '/')))
                        .toList()) {
                    hash.update(path.relativize(file)
                            .toString()
                            .replace('\\', '/')
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    hash.update((byte) 0);
                    hash.update(HexFormat.of().parseHex(digest(file)));
                }
            }
        } else hash.update(Files.readAllBytes(path));
        return HexFormat.of().formatHex(hash.digest());
    }

    private static void rejectUnsafeOutput(Path output, Path project, Path game) throws IOException {
        Path ancestor = output;
        while (ancestor != null && !Files.exists(ancestor)) ancestor = ancestor.getParent();
        if (ancestor == null) throw new IOException("Cannot resolve output directory parent: " + output);
        Path canonical =
                ancestor.toRealPath().resolve(ancestor.relativize(output)).normalize();
        if (canonical.equals(project)
                || canonical.startsWith(project)
                || canonical.equals(game)
                || canonical.startsWith(game)) {
            throw new IOException("Output directory must be outside the repository and installed game: " + output);
        }
    }

    /** Optional transport lag: unread socket data is held for the stall window in both directions,
     *  which delays even the small input frames a message-level buffer would otherwise absorb. */
    private static String lagProxy(String target) throws IOException {
        String spec = System.getenv("TORTODRONE_GFX_LAG");
        if (spec == null || spec.isBlank()) return target;
        var parts = spec.split(":");
        long stall;
        long interval;
        long delay;
        try {
            stall = Long.parseLong(parts[0].trim());
            interval = Math.max(stall + 1, Long.parseLong(parts[1].trim()));
            delay = parts.length > 2 ? Long.parseLong(parts[2].trim()) : 0;
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid TORTODRONE_GFX_LAG (stall:interval[:delay]): " + spec, invalid);
        }
        if (stall <= 0 || stall >= 30_000 || delay < 0)
            throw new IllegalArgumentException("Invalid TORTODRONE_GFX_LAG (stall:interval[:delay]): " + spec);
        int upstream = Integer.parseInt(target);
        var loopback = InetAddress.getByName("127.0.0.1");
        var listener = new ServerSocket(0, 64, loopback);
        var stalled = new AtomicBoolean();
        Thread.ofPlatform().daemon(true).name("lag-proxy").start(() -> {
            try {
                while (!listener.isClosed()) {
                    var client = listener.accept();
                    var server = new Socket(loopback, upstream);
                    client.setTcpNoDelay(true);
                    server.setTcpNoDelay(true);
                    pump(client, server, stalled);
                    pump(server, client, stalled);
                }
            } catch (IOException closed) {
            }
        });
        Thread.ofPlatform().daemon(true).name("lag-proxy-clock").start(() -> {
            try {
                Thread.sleep(delay);
                while (true) {
                    stalled.set(true);
                    Thread.sleep(stall);
                    stalled.set(false);
                    Thread.sleep(interval - stall);
                }
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            }
        });
        System.out.println("LAG: stall proxy 127.0.0.1:" + listener.getLocalPort() + " -> 127.0.0.1:" + target + " ("
                + stall + " ms every " + interval + " ms after " + delay + " ms)");
        return Integer.toString(listener.getLocalPort());
    }

    private static void pump(Socket from, Socket to, AtomicBoolean stalled) {
        Thread.ofPlatform().daemon(true).start(() -> {
            byte[] buffer = new byte[16_384];
            try (var input = from.getInputStream();
                    var output = to.getOutputStream()) {
                while (true) {
                    while (stalled.get()) Thread.sleep(2);
                    int read = input.read(buffer);
                    if (read < 0) break;
                    while (stalled.get()) Thread.sleep(2);
                    output.write(buffer, 0, read);
                    output.flush();
                }
            } catch (IOException | InterruptedException closed) {
            }
            try {
                to.close();
            } catch (IOException ignored) {
            }
        });
    }
}
