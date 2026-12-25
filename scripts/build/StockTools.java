import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Read-only installed-client exporters/checks, with disposable home/preferences and Java 25 compilation. */
public final class StockTools {
    /** Deployment JAR; TORTODRONE_DEPLOYMENT overrides the dist/ default. */
    private static Path deploymentJar() {
        return Path.of(System.getenv().getOrDefault("TORTODRONE_DEPLOYMENT", "dist"), "tortodrone.jar")
                .toAbsolutePath();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2)
            throw new IllegalArgumentException(
                    "Usage: java scripts/build/StockTools.java previews|items|weapons|fires|fire-compact|equipment|item-use|scene|test-arena|pvp-arena|monster-roster|monster-catalog|monster-bodies|haven|town|town-check|recipes|craft-check|probes-compile game-directory [arguments]");
        Path project = Path.of("").toAbsolutePath();
        if (args[0].equals("fire-compact")) {
            if (args.length != 3)
                throw new IllegalArgumentException(
                        "fire-compact expects plain-json compressed-json.gz; no game install needed");
            var catalog = org.tortodrone.core.world.FireCatalog.load(Path.of(args[1]));
            org.tortodrone.core.world.FireCatalog.writeCompressed(
                    Path.of(args[2]), catalog.entries(), catalog.unsupportedTypes());
            System.out.println("PASS: compacted " + catalog.entries().size() + " fire entries into " + args[2]);
            return;
        }
        Path game = args[1].equals("-")
                ? org.tortodrone.server.SteamClientLocator.find(org.tortodrone.server.SteamClientLocator.roots(
                                Path.of(System.getProperty("user.home")),
                                System.getProperty("os.name"),
                                System.getenv()))
                        .orElseThrow(() -> new IOException("Spiral Knights was not found; pass its install directory"))
                : Path.of(args[1]).toAbsolutePath();
        if (!Files.isRegularFile(game.resolve("code/projectx-pcode.jar")))
            throw new IOException("Missing installed stock game JAR");
        String fixture;
        var sources = new ArrayList<Path>();
        var fixtureArgs = new ArrayList<String>(List.of(game.toString()));
        switch (args[0]) {
            case "probes-compile" -> {
                if (args.length != 2) throw new IllegalArgumentException("probes-compile expects game-directory");
                String cp = game.resolve("code/projectx-pcode.jar")
                        + File.pathSeparator
                        + game.resolve("code")
                        + File.separator
                        + "*"
                        + File.pathSeparator
                        + deploymentJar();
                Path compat = project.resolve("scripts/compat");
                Path scratch = Files.createTempDirectory("tortodrone-probes-compile-");
                var probes = new ArrayList<Path>();
                try (var listed = Files.list(compat)) {
                    listed.filter(path -> path.getFileName().toString().endsWith(".java"))
                            .forEach(probes::add);
                }
                probes.sort(null);
                var stale = new ArrayList<String>();
                for (Path probe : probes) {
                    Process child = new ProcessBuilder(
                                    executable("javac"),
                                    "--release",
                                    "25",
                                    "-sourcepath",
                                    compat.toString(),
                                    "-cp",
                                    cp,
                                    "-d",
                                    scratch.toString(),
                                    probe.toString())
                            .redirectErrorStream(true)
                            .start();
                    String output = new String(child.getInputStream().readAllBytes());
                    if (child.waitFor() == 0) continue;
                    var first = new ArrayList<String>();
                    output.lines()
                            .filter(line -> line.contains(": error:"))
                            .limit(3)
                            .forEach(line -> first.add(line.replace(compat + File.separator, "")));
                    stale.add(probe.getFileName().toString());
                    System.out.println("STALE " + probe.getFileName());
                    first.forEach(line -> System.out.println("  " + line));
                }
                System.out.println((stale.isEmpty() ? "PASS: " : "FAIL: ")
                        + (probes.size() - stale.size())
                        + " of "
                        + probes.size()
                        + " compat probes compile against the installed client");
                if (!stale.isEmpty()) System.exit(1);
                return;
            }
            case "entry-state-check" -> {
                fixture = "EntryStateCompatibility";
                for (String source : List.of("EntryStateCompatibility", "FireCompatibility"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "scene-entry-inspect" -> {
                if (args.length < 4)
                    throw new IllegalArgumentException(
                            "scene-entry-inspect expects game-directory original-scene entry-keys...");
                fixture = "SceneEntryInspect";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.addAll(Arrays.asList(args).subList(3, args.length));
                sources.add(project.resolve("scripts/compat/SceneEntryInspect.java"));
                sources.add(project.resolve("scripts/compat/OpeningMissionCompatibility.java"));
            }
            case "mission-protocol-check" -> fixture = "MissionProtocolCompatibility";
            case "opening-gate-check" -> {
                if (args.length != 5)
                    throw new IllegalArgumentException(
                            "opening-gate-check expects game-directory base-deployment original-337-export original-218-export");
                fixture = "org.tortodrone.server.network.OpeningGateCompatibility";
                for (int i = 2; i < 5; i++)
                    fixtureArgs.add(Path.of(args[i]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/OpeningGateCompatibility.java"));
            }
            case "generator-play-check" -> {
                if (args.length != 5)
                    throw new IllegalArgumentException(
                            "generator-play-check expects game-directory base-deployment original-337-export original-218-export");
                fixture = "org.tortodrone.server.network.GeneratorPlayCompatibility";
                for (int i = 2; i < 5; i++)
                    fixtureArgs.add(Path.of(args[i]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/GeneratorPlayCompatibility.java"));
                sources.add(project.resolve("scripts/compat/OpeningGateCompatibility.java"));
            }
            case "opening-missions-check" -> fixture = "OpeningMissionCompatibility";
            case "camp-story-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "camp-story-check expects game-directory deployment-with-original-Camp");
                fixture = "org.tortodrone.server.network.CampStoryCompatibility";
                fixtureArgs.clear();
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/CampStoryCompatibility.java"));
            }
            case "objectives-check" -> fixture = "ObjectiveCompatibility";
            case "opening-sessions-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "opening-sessions-check expects game-directory deployment-directory");
                fixture = "org.tortodrone.server.network.OpeningSessionCheck";
                fixtureArgs.clear();
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/OpeningSessionCheck.java"));
            }
            case "scene-floors-check" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "scene-floors-check expects game-directory original-scene prepared-scene-directory");
                fixture = "SceneFloorCompatibility";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
            }
            case "webui-presentation" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "webui-presentation expects game-directory content-directory fresh-output-file");
                fixture = "WebUiPresentationExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
            }
            case "webui-assets" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("webui-assets expects game-directory fresh-output-directory");
                fixture = "WebUiAssetsExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
            }
            case "action-graphs-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("action-graphs-check expects game-directory");
                fixture = "ActionGraphCompatibility";
                for (String source : List.of(
                        "ActionGraphCompatibility",
                        "SceneContentExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport",
                        "SceneStatusExport",
                        "SceneMonsterExport",
                        "FireCatalogExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "monster-chains-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "monster-chains-check expects game-directory captured-activity-ledger");
                fixture = "MonsterChainCompatibility";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "MonsterChainCompatibility", "SceneMonsterExport", "FireCatalogExport", "SceneStatusExport"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "scene-rails-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("scene-rails-check expects game-directory archived-camp-scene");
                fixture = "SceneRailCompatibility";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "SceneRailCompatibility", "SceneCollisionExport", "FireCatalogExport", "SceneStatusExport"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "scene-actions-check" -> {
                if (args.length < 2 || args.length > 3)
                    throw new IllegalArgumentException(
                            "scene-actions-check expects game-directory [exported-tutorial-directory]");
                fixture = "SceneActionCompatibility";
                if (args.length == 3)
                    fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "SceneActionCompatibility",
                        "SceneContentExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport",
                        "SceneStatusExport",
                        "SceneMonsterExport",
                        "FireCatalogExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "party-check" -> fixture = "PartyCompatibility";
            case "tutorial-squad-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "tutorial-squad-check expects game-directory deployment-with-original-tutorial");
                fixture = "org.tortodrone.world.TutorialSquadCompatibility";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/TutorialSquadCompatibility.java"));
            }
            case "tutorial-floor-check" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "tutorial-floor-check expects game-directory disposable-deployment-with-original-maps");
                fixture = "org.tortodrone.server.network.TutorialFloorCompatibility";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/TutorialFloorCompatibility.java"));
            }
            case "item-actions" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("item-actions expects game-directory fresh-output-file");
                fixture = "SceneItemExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "SceneItemExport",
                        "SceneContentExport",
                        "ScenePlayerStatsExport",
                        "SceneStatusExport",
                        "SceneMonsterExport",
                        "FireCatalogExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "item-use" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("item-use expects game-directory fresh-output-file");
                fixture = "ItemUseExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "ItemUseExport",
                        "SceneItemExport",
                        "SceneContentExport",
                        "ScenePlayerStatsExport",
                        "SceneStatusExport",
                        "SceneMonsterExport",
                        "FireCatalogExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "gear-stats-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("gear-stats-check expects game-directory");
                fixture = "GearStatsCompatibility";
            }
            case "gear-stats" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "gear-stats expects game-directory content-directory fresh-output-file");
                fixture = "GearStatsExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
            }
            case "animated-items-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("animated-items-check expects game-directory");
                fixture = "AnimatedItemsCompatibility";
            }
            case "dialogue-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("dialogue-check expects game-directory");
                fixture = "DialogueCompatibility";
            }
            case "exchange-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("exchange-check expects game-directory");
                fixture = "ExchangeCompatibility";
            }
            case "previews" -> {
                if (args.length != 2) throw new IllegalArgumentException("previews expects only a game directory");
                fixture = "PreviewCompatibility";
                fixtureArgs.add(
                        project.resolve("src/main/resources/starter-models.txt").toString());
                if (!Files.isRegularFile(deploymentJar()))
                    throw new IOException("Build the server JAR before checking previews: ./gradlew buildServer");
            }
            case "items" -> {
                if (args.length > 3)
                    throw new IllegalArgumentException("items expects game directory [fresh-output-directory]");
                fixture = "ItemCatalogExport";
                fixtureArgs.add(
                        args.length == 3
                                ? Path.of(args[2]).toAbsolutePath().toString()
                                : deploymentJar()
                                        .getParent()
                                        .resolve("exports/items")
                                        .toString());
                if (!Files.isRegularFile(deploymentJar()))
                    throw new IOException("Build the server JAR before exporting items: ./gradlew buildServer");
            }
            case "gear-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("gear-check expects game-directory");
                fixture = "GearProgressionCompatibility";
            }
            case "gear-progression" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "gear-progression expects game-directory fresh-output-directory");
                fixture = "GearProgressionExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
            }
            case "pets" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("pets expects game-directory fresh-output-directory");
                fixture = "PetCatalogExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "PetCatalogExport",
                        "SceneStatusExport",
                        "FireCatalogExport",
                        "SceneContentExport",
                        "SceneMonsterExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport",
                        "SceneCollisionExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "pet-timings" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "pet-timings expects game-directory existing-catalogue fresh-output-directory");
                fixture = "PetCatalogExport";
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "PetCatalogExport",
                        "SceneStatusExport",
                        "FireCatalogExport",
                        "SceneContentExport",
                        "SceneMonsterExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport",
                        "SceneCollisionExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "fragmentation-fires", "vortex-fires", "status-bombs", "sealed-fires", "turbillion-fires" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            args[0] + " expects game-directory existing-catalogue fresh-output-directory");
                fixture = "FireCatalogExport";
                sources.add(project.resolve("scripts/compat/FireCatalogExport.java"));
                sources.add(project.resolve("scripts/compat/SceneStatusExport.java"));
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                if (args[0].equals("vortex-fires")) fixtureArgs.add("--vortex");
                if (args[0].equals("status-bombs")) fixtureArgs.add("--status-bombs");
                if (args[0].equals("sealed-fires")) fixtureArgs.add("--sealed");
                if (args[0].equals("turbillion-fires")) fixtureArgs.add("--turbillion");
            }
            case "gameplay-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("gameplay-check expects game-directory");
                fixture = "GameplayCompatibility";
            }
            case "gameplay-parity-check" -> {
                if (args.length != 2)
                    throw new IllegalArgumentException("gameplay-parity-check expects game-directory");
                fixture = "GameplayParityCompatibility";
                for (String source : List.of("GameplayParityCompatibility", "FireCompatibility"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "restoration-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("restoration-check expects game-directory");
                fixture = "RestorationCompatibility";
                for (String source : List.of("RestorationCompatibility", "FireCompatibility"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "custom-weapon-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("custom-weapon-check expects game-directory");
                fixture = "CustomWeaponCompatibility";
            }
            case "restoration" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("restoration expects game-directory fresh-output-file");
                fixture = "RestorationExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of("RestorationExport", "FireCatalogExport", "SceneStatusExport"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "fires" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("fires expects game-directory fresh-output-directory");
                fixture = "FireCatalogExport";
                sources.add(project.resolve("scripts/compat/FireCatalogExport.java"));
                sources.add(project.resolve("scripts/compat/SceneStatusExport.java"));
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
            }
            case "fire-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("fire-check expects game-directory");
                fixture = "FireCompatibility";
                fixtureArgs.clear();
                fixtureArgs.add(
                        project.resolve("content/_internal/fires.json.gz").toString());
            }
            case "weapons" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("weapons expects game-directory fresh-output-directory");
                fixture = "WeaponCatalogExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
            }
            case "equipment" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "equipment expects game-directory grant-catalog.json fresh-output-directory");
                fixture = "EquipmentCatalogExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
            }
            case "town-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("town-check expects game-directory");
                fixture = "TownCompatibility";
            }
            case "recipes" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("recipes expects game-directory fresh-output-directory");
                fixture = "RecipeCatalogExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/RecipeCatalogExport.java"));
            }
            case "recipes-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("recipes-check expects game-directory");
                fixture = "RecipeCatalogExport";
                fixtureArgs.add("--verify-content");
                sources.add(project.resolve("scripts/compat/RecipeCatalogExport.java"));
            }
            case "craft-check" -> {
                if (args.length != 2) throw new IllegalArgumentException("craft-check expects game-directory");
                fixture = "CraftCompatibility";
                sources.add(project.resolve("scripts/compat/CraftCompatibility.java"));
            }
            case "statuses" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("statuses expects game-directory fresh-output-file");
                fixture = "StatusRuntimeExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "StatusRuntimeExport", "SceneStatusExport", "ScenePlayerStatsExport", "FireCatalogExport"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "town-services" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "town-services expects game-directory maps-directory fresh-output-directory");
                fixture = "TownServicesExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
                for (String source : List.of("TownServicesExport", "SceneStatusExport", "FireCatalogExport"))
                    sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "town" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "town expects game-directory maps-directory fresh-output-directory");
                fixture = "TownSceneExport";
                fixtureArgs.add(
                        args[2].equals("--accessories")
                                ? args[2]
                                : Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add(Path.of(args[3]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/TownSceneExport.java"));
            }
            case "collision" -> {
                if (args.length != 3 && args.length != 4)
                    throw new IllegalArgumentException("collision expects game-directory maps-root [--force]");
                fixture = "SceneCollisionTool";
                fixtureArgs.addAll(Arrays.asList(args).subList(2, args.length));
                sources.add(project.resolve("scripts/build/SceneCollisionTool.java"));
                sources.add(project.resolve("scripts/build/CollisionPackExport.java"));
                sources.add(project.resolve("scripts/compat/SceneCollisionExport.java"));
            }
            case "monster-roster" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException("monster-roster expects game-directory fresh-output-directory");
                fixture = "MonsterRosterExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                for (String source : List.of(
                        "MonsterRosterExport",
                        "SceneMonsterExport",
                        "FireCatalogExport",
                        "SceneStatusExport",
                        "SceneContentExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "monster-catalog" -> {
                if (args.length != 4 || !args[3].equals("--catalog"))
                    throw new IllegalArgumentException(
                            "monster-catalog expects game-directory fresh-output-directory --catalog");
                fixture = "MonsterRosterExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                fixtureArgs.add("--catalog");
                for (String source : List.of(
                        "MonsterRosterExport",
                        "SceneMonsterExport",
                        "FireCatalogExport",
                        "SceneStatusExport",
                        "SceneContentExport",
                        "SceneItemExport",
                        "ScenePlayerStatsExport")) sources.add(project.resolve("scripts/compat/" + source + ".java"));
            }
            case "monster-bodies" -> {
                if (args.length != 3)
                    throw new IllegalArgumentException(
                            "monster-bodies expects game-directory content-monsters-directory");
                fixture = "MonsterBodyExport";
                fixtureArgs.add(Path.of(args[2]).toAbsolutePath().toString());
                sources.add(project.resolve("scripts/compat/MonsterBodyExport.java"));
            }
            case "test-arena" -> {
                if (args.length != 4)
                    throw new IllegalArgumentException(
                            "test-arena expects game-directory map-folder stock-training-scene.dat");
                fixture = "TestArenaScene";
                fixtureArgs.addAll(Arrays.asList(args).subList(2, args.length));
                sources.add(project.resolve("scripts/compat/TestArenaScene.java"));
            }
            case "pvp-arena" -> {
                if (args.length != 5)
                    throw new IllegalArgumentException(
                            "pvp-arena expects game-directory map-folder stock-training-scene.dat"
                                    + " stock-outdoor-scene.dat");
                fixture = "PvpArenaScene";
                fixtureArgs.addAll(Arrays.asList(args).subList(2, args.length));
                sources.add(project.resolve("scripts/compat/PvpArenaScene.java"));
            }
            case "scene" -> {
                // Positional count, ignoring the flags a map source may add.
                int count = 0;
                for (int i = 0; i < args.length; i++)
                    if (args[i].equals("--content")) continue;
                    else if (args[i].equals("--depth") || args[i].equals("--kind") || args[i].equals("--id")) i++;
                    else count++;
                if (count != 6 && count != 8)
                    throw new IllegalArgumentException(
                            "scene expects game-directory scene-source output-directory zone-id zone-name"
                                    + " [spawn-x spawn-y] [--depth N] [--content] [--kind K] [--id N]");
                fixture = "ScenePackExport";
                fixtureArgs.addAll(Arrays.asList(args).subList(2, args.length));
                sources.add(project.resolve("scripts/compat/ScenePackExport.java"));
            }
            default -> throw new IllegalArgumentException("Unknown stock tool");
        }
        if (args[0].equals("scene") || args[0].equals("haven") || args[0].equals("town")) {
            sources.add(project.resolve("scripts/compat/SceneContentExport.java"));
            sources.add(project.resolve("scripts/compat/SceneCollisionExport.java"));
            sources.add(project.resolve("scripts/compat/ScenePlayerStatsExport.java"));
            sources.add(project.resolve("scripts/compat/SceneMonsterExport.java"));
            sources.add(project.resolve("scripts/compat/SceneItemExport.java"));
            sources.add(project.resolve("scripts/compat/SceneStatusExport.java"));
            sources.add(project.resolve("scripts/compat/FireCatalogExport.java"));
        }
        if (sources.isEmpty()) sources.add(project.resolve("scripts/compat/" + fixture + ".java"));
        // FireCatalogExport reuses scene helpers; always compile their transitive source set.
        if (sources.contains(project.resolve("scripts/compat/FireCatalogExport.java"))
                || sources.contains(project.resolve("scripts/compat/SceneContentExport.java")))
            for (String source :
                    List.of("SceneContentExport", "SceneItemExport", "ScenePlayerStatsExport", "SceneMonsterExport")) {
                Path path = project.resolve("scripts/compat/" + source + ".java");
                if (!sources.contains(path)) sources.add(path);
            }
        // Probes share assertions/frame helpers; add the sibling sources so an explicit javac run resolves them.
        sources.add(project.resolve("scripts/compat/Harness.java"));
        sources.add(project.resolve("scripts/compat/NativeConfig.java"));
        Path scratch = Files.createTempDirectory("tortodrone-stock-tool-");
        try {
            String cp = game.resolve("code/projectx-pcode.jar") + File.pathSeparator + game.resolve("code")
                    + File.separator + "*" + File.pathSeparator + deploymentJar();
            var compile = new ArrayList<>(
                    List.of(executable("javac"), "--release", "25", "-cp", cp, "-d", scratch.toString()));
            for (Path source : sources) compile.add(source.toString());
            run(compile);
            var command = new ArrayList<>(List.of(
                    executable("java"),
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "-Djava.awt.headless=true",
                    "-Dno_unpack_resources=true",
                    "-Dtortodrone.deployment="
                            + System.getProperty(
                                    "tortodrone.deployment",
                                    deploymentJar().getParent().toString()),
                    "-Duser.home=" + scratch.resolve("home"),
                    "-Djava.util.prefs.userRoot=" + scratch.resolve("prefs"),
                    "-Djava.util.prefs.systemRoot=" + scratch.resolve("system-prefs"),
                    "-cp",
                    scratch + File.pathSeparator + cp,
                    fixture));
            command.addAll(fixtureArgs);
            run(command);
        } finally {
            try (var paths = Files.walk(scratch)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static String executable(String name) {
        return Path.of(System.getProperty("java.home"), "bin", name).toString();
    }

    private static void run(List<String> command) throws Exception {
        Process child = new ProcessBuilder(command).inheritIO().start();
        Thread cleanup = new Thread(() -> stop(child));
        Runtime.getRuntime().addShutdownHook(cleanup);
        try {
            int timeout = Integer.getInteger("tortodrone.stockToolTimeoutSeconds", 180);
            if (timeout < 1 || timeout > 900) throw new IOException("Stock tool timeout must be 1-900 seconds");
            if (!child.waitFor(timeout, TimeUnit.SECONDS)) throw new IOException("Stock tool timed out");
            if (child.exitValue() != 0) throw new IOException("Stock tool failed with exit " + child.exitValue());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } finally {
            stop(child);
            try {
                Runtime.getRuntime().removeShutdownHook(cleanup);
            } catch (IllegalStateException shuttingDown) {
                /* The registered hook is already stopping the child. */
            }
        }
    }

    private static void stop(Process child) {
        boolean interrupted = Thread.interrupted();
        try {
            if (!child.isAlive()) return;
            child.destroy();
            try {
                if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly();
            } catch (InterruptedException e) {
                interrupted = true;
                child.destroyForcibly();
            }
            interrupted = awaitExit(child, interrupted);
        } finally {
            if (Thread.interrupted()) interrupted = true;
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static boolean awaitExit(Process child, boolean interrupted) {
        while (child.isAlive()) {
            try {
                child.waitFor();
            } catch (InterruptedException e) {
                interrupted = true;
                child.destroyForcibly();
            }
        }
        return interrupted;
    }
}
