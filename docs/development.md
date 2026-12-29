# Development and verification

Start with [CONTRIBUTING.md](../CONTRIBUTING.md) and the files relevant to your task. Source code, current tests, and the **unchanged stock client** override older docs. Keep test accounts, server state, client preferences, and processes disposable; never modify the installed client or active deployment.

## Verification policy

Choose the smallest check that proves the change and stop once acceptance criteria pass:

1. Check affected code and add or update a focused regression for behavior changes.
2. **Docs-only changes:** review diffs and links; no Java tests.
3. **Code/content changes:** run `./gradlew testUnit -PunitTests=AffectedTest,OtherAffectedTest`. Use `./gradlew build` for compile/package/Spotless/`checkModuleGraph` checks without running tests.
4. **Auth, storage, trades, protocol, concurrency:** include positive/negative, ownership, and rollback tests plus relevant packaged integration checks.
5. **Client-visible changes:** run one isolated stock-client graphical scenario only when behavior cannot be verified otherwise (rendering, animations, HUD, live scene transitions). If graphical acceptance is required but unavailable, report it as **not verified**.
6. **Full suite (`./gradlew testAll`) and benchmarks:** opt-in only with explicit owner authorization.

Stop only test processes you started, run `git diff --check`, and report only verification actually performed (plus anything skipped or unavailable). Never claim graphical parity from a passing network fixture.

## Build and test (JDK 25)

```sh
./gradlew build                  # DEFAULT: server JAR, WebUI, prepared content, Spotless, module graph (no tests)
./gradlew build -PpostgresPlatforms=linux-amd64,linux-arm64v8,windows-amd64,darwin-amd64,darwin-arm64v8
                                 # package every bundled PostgreSQL platform (release archive)
./gradlew checkModuleGraph       # verify seven-project dependency edges
./gradlew buildServer            # package server JAR, WebUI, and unified content
./gradlew testUnit -PunitTests=SceneSimulationTest,MovementCollisionTest  # focused unit programs
./gradlew testUnit               # all standalone unit programs (slow; prefer -PunitTests)
./gradlew testIntegration        # all packaged integration tests
./gradlew testAll                # full suite (explicit owner authorization only)
./gradlew testProcessCleanup     # cleanup integration check
./gradlew prepareContent         # offline validation/copy + exact-duplicate check
./gradlew prepareMaps
./gradlew checkContentDuplication  # fail on unlisted exact-duplicate content files
./gradlew reportContentDuplication # advisory repeated-line / identical-subtree report
./gradlew refreshContentManifest # maintainer: republish content digests (keep owned.* history)
./gradlew spotlessApply          # format Java sources (palantir-java-format; build-only)
./gradlew benchmark --args="--seconds 20 --instances 4 --clients 300" # explicit perf work only
```

### Standalone unit suite and sharding

Unit tests are standalone `main` programs, **not JUnit** (`--tests` is unsupported). Use `-PunitTests=SimpleName,OtherTest` (or FQCNs); unknown, empty, or ambiguous names fail. Programs run sequentially in one JVM and report durations slowest-first.

Storage tests need PostgreSQL. `PostgresFixture` starts (or reuses) container `tortodrone-test-postgres` (`postgres:17`, `127.0.0.1:55432`, user/password/db `tortodrone`) on first use; set `TORTODRONE_STORAGE_URL`/`_USERNAME`/`_PASSWORD` to use an existing server instead. `LocalPostgresTest` instead exercises the bundled server end to end and needs no container. Each test data directory maps to its own `td_<hash>` schema under that server, so programs never share rows. `scripts/postgres-fixture.sh` provides the same container for graphical and integration runs. Never point tests at owner data or a production schema; the backup assertion is skipped when `pg_dump` is not installed (`TORTODRONE_PG_DUMP` overrides the binary).

For sharded CI or full runs, `-PunitShard=<k>/<n>` slices tests deterministically by measured duration using `scripts/tests/unit-timings.properties` (overridden locally by `build/unit-timings.properties` after a whole-suite run).

You can also invoke `StandaloneTestSuite` directly after `./gradlew build testClasses`:

```sh
# Linux / macOS (Windows PowerShell/CMD uses ';' in -cp and .\gradlew.bat)
java --enable-native-access=ALL-UNNAMED \
  -cp 'dist/tortodrone.jar:build/classes/java/test' \
  org.tortodrone.support.StandaloneTestSuite \
  org.tortodrone.world.SceneCatalogTest \
  org.tortodrone.world.SceneSimulationTest
```

### Build and CI details

- **CI (`.github/workflows/tests.yml`):** runs on PRs and `main` pushes (docs-only changes skipped; newer pushes cancel older runs): one job runs `./gradlew build` to compile and package the server, WebUI and content with Spotless and module-graph checks, without running any test suite. Tests are run locally. Release tags (`v<VERSION>`) run `.github/workflows/release.yml`, which verifies the tag, builds `portableZip` with all bundled PostgreSQL platforms, checks the release contents and publishes the GitHub Release without running tests.
- **Module and bytecode checks:** `buildServer` runs `checkModuleGraph` and `checkBytecodeDependencies` (`jdeps` over the packaged JAR), enforcing declared module edges (including no `server -> web` dependency).
- **Incremental tasks:** `validateContent`, `prepareContent`, and `checkContentDuplication` track inputs/outputs and stay `UP-TO-DATE` on unchanged trees.
- **Deployment redirection:** override `dist/` with `-PdeploymentOutput=<path>` or `TORTODRONE_DEPLOYMENT=<path>`. Test JVMs set `java.io.tmpdir` to `build/test-tmp`, and a shared build-service slot serializes regression runs.
- **Safety:** `runServer` touches real `dist/data/`. `clean` removes build outputs but preserves `dist/data/`, `dist/content/`, and legacy `dist/deps/`. Gradle wrapper and `gradle/verification-metadata.xml` pin integrity; cached builds work with `--offline`.

## Test by change type

| Change | Default checks | Escalate only when needed |
| --- | --- | --- |
| Docs / comments / no-op refactor | Diff and link review (compile only if code changed) | None |
| Ordinary Java / content | `build` + affected `-PunitTests` | Related integration if crossing services |
| Protocol, auth, storage, trades | Targeted positive/negative/ownership/rollback tests | Packaged integration or stock-reader probe |
| Scene or portal logic | Map/simulation tests | Stock enter/return or two-client check |
| Items / combat | Catalog, damage, equipment tests | One isolated graphical scenario for visible effects |
| WebUI | `node --test src/test/webui/*-test.mjs` + backend unit tests | Disposable browser fixture |
| Performance / concurrency | Focused correctness/race tests | Benchmark only for explicit perf work |
| Release / cross-cutting | Focused checks (`testAll` only with owner approval) | Relevant stock-client acceptance |

## Stock client compatibility

Read-only compatibility tools against a separate installed game directory:

```sh
./gradlew build
java -cp dist/tortodrone.jar scripts/compat/CheckClientWorld.java "/path/to/Spiral Knights"
java -cp dist/tortodrone.jar scripts/compat/CheckCombatRendering.java "/path/to/Spiral Knights" /tmp/tortodrone-combat-check
java scripts/build/StockTools.java previews "/path/to/Spiral Knights"
```

- `scripts/compat/` holds targeted probes (handshake, account, scene, portal, inspection, trade, item, emote, weapon, fire, Ready Room, dialogue, Depot, gameplay wire, confetti). Probes share `Harness.java` and `NativeConfig.java`.
- `scripts/compat/` is compiled on demand, not by Gradle. Check probe health against an installed client with:
  ```sh
  java --class-path dist/tortodrone.jar scripts/build/StockTools.java probes-compile "/path/to/Spiral Knights"
  ```
  Stale probes fail when obfuscated client members move across client updates; a probe file's presence is not evidence of coverage.
- **Gap:** there is no stock-client guild probe yet. Guild wire records are pinned by `GuildWireTest`, but end-to-end decoding through the stock `GuildObject` marshaller awaits mapping the installed client's obfuscated guild classes.
- `scripts/build/StockTools.java` also handles read-only exports (`scene`, `items`, `weapons`, `fires`, `fire-compact`, `equipment`, `previews`, `webui-assets`, `webui-presentation`, `monster-roster`, `monster-catalog`) into fresh output directories.

### Opening the real client for a graphical check

`scripts/graphical-test.sh` launches the **unmodified installed client** against a disposable server in an isolated sandbox (`-Duser.home`, `-Djava.util.prefs.userRoot`, `-Djava.io.tmpdir`). Owner deployments, saves, and preferences are never touched.

```sh
scripts/graphical-test.sh list                     # list all scenarios
scripts/graphical-test.sh explore 337              # enter scene by native id, verify movement
scripts/graphical-test.sh explore-interact 337     # walk to authored prop and interact
scripts/graphical-test.sh explore-exit 1           # walk collision route into exit portal
scripts/graphical-test.sh playability              # Haven -> /training -> /haven smoke
scripts/graphical-test.sh rapid                    # fast combat sweep in Advanced Training (294)
scripts/graphical-test.sh admin-tools               # GM F3 Sprite Creator + Actor Spawner
scripts/graphical-test.sh gftest                    # fast per-case gameplay regression
scripts/graphical-test.sh gftest --full             # every monster/tier/charge/service
scripts/graphical-test.sh gftest --only=blaster     # rerun matching cases only
scripts/graphical-test.sh gftest --gftest-authored-charge  # shipped charge timings, no compression
```

- **Arguments:** `<scenario> [scene-id] [game-dir] [output-dir]`. `game-dir` defaults to `$SPIRAL_KNIGHTS_DIR` or the Linux Steam library path; `output-dir` must not exist and defaults to `/tmp/tortodrone-graphical-<scenario>-<timestamp>`. Set `TORTODRONE_SKIP_BUILD=1` to reuse `dist/tortodrone.jar`, and `TORTODRONE_DEPLOYMENT` to override `dist/`.
- **Display and `LD_LIBRARY_PATH`:** `DISPLAY` or `WAYLAND_DISPLAY` is required. Strip any inherited `LD_LIBRARY_PATH` that shadows the client's GL/AL libraries (otherwise the client fails with `Couldn't create window`):
  ```sh
  env -u LD_LIBRARY_PATH DISPLAY=:0 scripts/graphical-test.sh explore 337 "/path/to/Spiral Knights" /tmp/gfx-337
  ```
- **Artifacts:** every run writes `run.log`, `session/client.log`, `session/server.log`, and `session/captures/`. Check `RESULT PASS|FAIL` in `run.log` **and** inspect `session/client.log`: wire/codec errors (`ClassCastException`, `Failure reading streamable field`, `m.disconnected`) indicate client-visible server defects, while helper `AssertionError`s indicate harness walk/prompt issues.
- **Focus and concurrency:** run one scenario at a time unless using separate `TORTODRONE_GFX_WINDOW` placements; an unfocused stock client pauses input and animation. Confirm no stale run remains (`pgrep -fa CheckCombatRendering`) before starting another.
- **Input wrapper (`SK_NOPAD`):** clients launch through `~/.local/bin/sk-nopad` if present (override with `SK_NOPAD`) so evdev devices are not mistaken for controllers. If missing, the client launches directly and logs `LAUNCH: client wrapper missing`.
- **`manual` mode:** interactive fullscreen session for the owner only (never automated acceptance). Opens a terminal tailing `session/server.log` (`alacritty`, `foot`, `kitty`, or `xterm`; override with `TORTODRONE_MANUAL_TERMINAL`) and ends when the game window closes.

**Window size and position (`TORTODRONE_GFX_WINDOW`):** by default, automated runs let the stock client open its own floating 1024×600 windowed mode without overriding or pinning. Only `manual` runs fullscreen. Explicit values pin the size (`glfwSetWindowSizeLimits` min = max) so tiling compositors cannot stretch captures:

| Value | Window |
| --- | --- |
| unset or `default` | Stock client's own 1024×600 floating window |
| `left` / `right` | `max(1024, desktop/2)` × `max(600, desktop/2)` pinned at top-left or top-right |
| `center` | Same size, window-manager origin |
| `half` | Half desktop width × full height at `0,0` (note: under 1024 px wide on 1920 desktops triggers the client's "Window too small" overlay) |
| `<w>x<h>` / `<w>x<h>+<x>+<y>` | Exact desktop pixel size (and optional origin) |

Every run logs `WINDOW: windowed=... window=... pos=... framebuffer=...`; trust those measured numbers (Wayland compositors may ignore requested origins).

**AWT windows on Wayland:** every client the runner starts gets `_JAVA_AWT_WM_NONREPARENTING=1`, because X11 clients under a Wayland compositor (niri, sway) are never reparented and AWT/Swing windows such as the F3 admin dashboard would otherwise stay blank white. The game window itself is GLFW and unaffected. A hand-launched client needs the same variable for the dashboard to paint; see `docs/admin-tools.md`.

**Opt-in knobs (off by default):**
- `TORTODRONE_GFX_TRACE=1` — prints `explore` rendered-vs-authoritative drift every 250 ms.
- `TORTODRONE_GFX_LAG=<stallMs>:<intervalMs>[:<startDelayMs>]` — injects a loopback stall proxy for lag investigations (models delayed delivery only, not packet loss).
- `TORTODRONE_GFX_JFR=<file>` — records a client JFR profile.
- `TORTODRONE_GFX_INTERACTION_MESSAGE` — pins the conversation an interaction scenario must open.

**Focused modes and caveats:**
- `playability` logs into Haven, runs `/training`, checks actors/movement/conversation/Vial/sword/gun/bomb, and returns with `/haven`.
- `rapid` uses a `--seed-rapid` GM knight, moves directly to Advanced Training (294), equips armor/shield, sweeps 23 sword/gun/bomb/shield/sprite actions (holding real charges for bombs), and tests a native shield bump.
- `admin-tools` uses a `--seed-admin` GM knight, moves to Advanced Training (294), opens the stock F3 dashboard below its normal permission gate, selects the derived `Drakon, Divine` battle sprite in Sprite Creator (which streams its resolved values as reference arguments), and spawns the catalogued `chromalisk_whelp` type through Actor Spawner, asserting the client's live sprite and monster state and capturing both Swing panels.
- `gftest` is the regression scenario: a `--seed-gftest` GM knight drives the authored two-row station layout (15 live station actors, one case per service kind in the default run), six `Training Bag` dummies, a six-family monster zoo and the mechanics yard (gallery pads, mineral nodes, heal/damage/respawn pads, tagged door with its timed switch, gold key and door, pressure plate and lever over the A/B2 spikes, and a breakable crate) on the `test` map `test/combat_lab` (id 1500), with real input flags, native item/sprite services and the stock client's own scene-dialog windows. The map's other authored fixtures (gallery pads, mineral nodes, damage/respawn pads, the timed switch and gold-key door, the plate/lever spike pair, the breakable crate) and the `pvp_arena` scene (id 1501) behind the lab elevator are verified by unit tests (`CombatLabGalleryTest`, `CombatLabMechanicsTest`, `PvpArenaTest`, `PvpRespawnTest`), not by the graphical scenario. Each case PASSes only when server state (HP, inventory, crowns, entity state) and client state (rendered actor/effect, no new exception) agree; failures record a screenshot, both logs and keep going. Results land in `report.json` beside `session/`, one row per case with its `kind`, `target`, plan `data`, `status`, `skip` reason, `durationMs` and screenshot name; the console ends with `SUMMARY`, one `SKIPPED:` line per skipped case and the five slowest cases. Every weapon case spawns a passive Royal Jelly target and requires authoritative damage, knockback and on-hit status; a charged case also holds the observed `CHARGE` pose for the authored `fullChargeAfterMs`, requires at least two nonzero activity samples after release and captures the swing. `system-knight-damage` and `system-knight-death` let a real stock monster hit and kill the disposable knight, and the fixture reset revives it. The harness never publishes invincibility, so any blink is the stock post-hit reaction. `system-damage-masks` hits a dummy whose authored damage flags match and then one whose flags do not: only the matching body may lose health. `system-curse-use` applies the stock curse, requires it to mark the equipped weapon, and requires using that weapon to damage its bearer. `system-player-status` waits for an authored Fire to burn the knight on its own cadence. `system-impulse` pushes a dummy east with a native `ImpartImpulse` and requires the authored door to stop it. The shop, catalogue-crafter and unbinder stations each complete a real round-trip through the open stock dialog's own marshaller (buy a served good, craft native catalogue recipe 0, unbind a seeded bound armour piece), and `system-heal-pad` wounds the knight standing on the authored pad and requires it to restore health. The default run covers one monster per catalogue family (7), one representative per distinct weapon combat graph plus one charged case for each graph with an exported charge action (67, two skips: the internal monster-only graph and the Dev-only Frost Sword with no exported fire graph; 36 cases are charged), the three unique battle sprites and their skill tiers (9, each required to produce the damage, status, self-status or shield its stock fire graph describes against a live target), one case per authored station kind (11) and nine system cases (movement, forge/heat, knight damage and death, heal pad, damage masks, curse use, player status, native impulse): 105 cases, two documented weapon skips. `--full` expands to all 222 supported monsters, every sprite attack tier, all charge levels and every deployed station. `--gftest-authored-charge` drops the sandbox's 500 ms charge compression, compares every client `ItemConfig.Weapon.chargeTime` with content in `system-charge-config`, and holds the shipped authored timings. Harness-only shortcuts (teleport, spawn/despawn, grants, meters, monster health overrides) live in `GfTestServer`/`GfTestProbe` and are never server or chat features.
- Extra `CheckCombatRendering` modes: `--town-dialogs-only` (12 rapid crafter open/close cycles verifying the 100-msg/s Town throttle and `TCP_NODELAY`), `--dialogue-only` (verifies localized Konway dialogue nodes; arbitrary literals are rejected), and `--depot-only` (Silver Key discount, Specials, debit/delivery, refused real-money billing).
- Ready Room is client-local with no server place object; party-event delivery starts at knight selection (`ReadyRoomSessionTest`, `ReadyRoomCompatibility`).
- Stock reader/network probes never prove visuals; quote the scenario's `RESULT PASS` line and what layer it proved.

## WebUI verification

Fast WebUI and backend checks:

```sh
node --test src/test/webui/*-test.mjs
node --check webui/assets/portal/app.js
./gradlew testUnit -PunitTests=WebIdentityStoreTest,WebUiTest,WebAdminServiceTest,ServerSettingsTest,MonitoringTest,CompanionInspectionTest,MetricHistoryTest
./gradlew integrationWebUi integrationConsole
```

- `src/test/webui/*-test.mjs` imports `webui/` modules directly (no build step) and verifies News serialization, chart inspection, stable table sorting, mail windows, search/filter logic, command-palette ranking, CSV/JSON export quoting/formula neutralization, preference coercion, backend-to-WebUI route coverage (`routes-test.mjs`), and narrow-screen/touch-target CSS rules (`responsive-test.mjs`).
- **Client artwork tests:** `./gradlew testUnit -PunitTests=ClientArtworkSetupTest,ClientArtworkStartupTest,MonitoringTest,WebUiTest` (uses owned synthetic PNG fixtures; Windows path logic is unit-tested on the host, not executed on Windows). `scripts/compat/WebUiAssetsCompatibility.java` checks the stock client exporter API without loading installed resources.
- **Equipment, companion, and News rules:** WebUI equipment writes require the account to be offline (`WebGearTest`, `NamedLoadoutsTest`, `InventoryExpiryTest`); live companion state comes from scene-owned state with strict ownership/session guards (`PetCombatTest`, `CompanionInspectionTest`); News uploads enforce PNG/JPEG, 1 MiB per file, 128 images, 32 MiB total.
- **Disposable browser regressions:** copy `src/test/webui/{acceptance,refinements,shell,icons}.js` into a disposable deployment's `webui/admin/app/assets/` (never package them or run against live data) and invoke their `run({disposable: true, ...})` entrypoints from a signed-in browser session.
- **Presentation metadata:** `content/shared/presentation.yml` stores deduplicated tooltip ratings, built-in bonuses, UV labels/ranks, and Sprite skill/perk names (no client classes or artwork). Regenerate read-only via:
  ```sh
  java scripts/build/StockTools.java webui-presentation "/path/to/Spiral Knights" content /tmp/fresh-presentation.json
  ```
- **Manual artwork optimization (maintainer optional):** normal first-start hosting prepares artwork automatically ([Operations](operations.md#first-start-webui-images); pass `--skip-client-assets` in isolated fixtures). For optional Pillow/WebP optimization:
  ```sh
  java scripts/build/StockTools.java webui-assets "/path/to/Spiral Knights" local/webui-assets
  python scripts/OptimizeWebUiAssets.py local/webui-assets local/webui-assets-optimized
  ./gradlew build
  node src/test/webui/assets-check.mjs dist/webui
  ```
  `buildWebui` overlays `local/webui-assets-optimized` (or `-PwebuiAssets=<path>`) into `dist/webui/assets/game/`. Keep extracted artwork in gitignored `local/`; never commit or redistribute it without rights.

See [WebUI](webui.md) for the shell, pages, accessibility, and endpoint map, and [Operations](operations.md#secure-webui-setup) for HTTP/TLS-proxy setup.

## Load testing

```sh
./gradlew benchmark --args="--session-only --clients 50,100,200,300"
./gradlew benchmark --args="--instances 4 --clients 300"
./gradlew benchmarkScenes --args=5000   # Haven, Hall of Heroes, Training microbenchmark
```

Run benchmarks only on an idle host for explicit performance work. `benchmark` simulates clients/inputs against disposable deployments; `benchmarkScenes` runs socket-free simulation loops reporting microseconds and allocated bytes per op. Neither measures graphical FPS or WAN behavior.

The 0.42.0 Phase 0 baseline measurements, thread/lock inventory, and wire-evidence digests are recorded in [Baseline](baseline.md).

## Editing, packaging, and release hygiene

- **No copied content:** use `content/shared/mechanics.yml` for shared mechanic overrides, `content/shared/loot/groups.yml` (`{shared: <name>}`) for repeated reward bodies, and `content/shared/loot/boxes.yml` for identical box definitions. `checkContentDuplication` fails unlisted copies. Keep imported mission rows structurally intact unless updating all four mission importers.
- **Formatting:** Java sources (`modules/`, `src/test/java/`, `scripts/`) use Spotless + palantir-java-format (`./gradlew spotlessApply`, checked by `./gradlew build`). Frontend JS/CSS uses hand-written 4-space style checked with `node --check`.
- **Key regression families:**
  - Unified content: `ContentManagerTest`, `SharedMechanicsTest`, `MigrationPackLoaderTest`.
  - Economy/catalog: `DepotStoreTest`, `DepotDefaultsTest`, `DepotGateTest`, `DepotSupportTest`, `GearSupportTest`, `VitapodTest`, `AuctionParityTest`, `SparseContentTest`.
  - Wire checks: `scripts/compat/GameplayCompatibility.java`, `scripts/compat/ConfettiCompatibility.java` (read-only reader checks, not visual proof).
- **Clean repo & releases:** never commit client assets, captures, secrets, `data/`, `build/`, or `dist/`. Bump `VERSION` only for deliberate behavioral releases; release tags must match `v<VERSION>` ([Operations](operations.md)). Inspect changes to `src/main/resources/THIRD-PARTY.md`, `src/main/resources/licenses/`, and `gradle/verification-metadata.xml` carefully.
