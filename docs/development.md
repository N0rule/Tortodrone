# Development and verification

Start with the [contributing rules](../CONTRIBUTING.md) and, when your checkout carries it, the local
`AGENTS.md` (deliberately untracked, so a fresh clone has none), then the files relevant to your
task. Source, current tests and the **unchanged stock client** outrank historical documentation. Keep
test accounts, server state, client preferences and processes disposable; do not modify the owner's
installed client or active deployment.

## Verification policy (FAST by default)

Choose the **least expensive check that proves the requested change**. Do not run the full test suite or launch the stock graphical client after every edit.

1. Check the specific source and add/update a focused regression for behavior changes.
2. For code changes use `./gradlew testUnit -PunitTests=AffectedTest,OtherAffectedTest` to compile/package and run only directly relevant programs. Use `./gradlew build` when checking compilation/packaging alone. For docs-only changes, review links and diffs instead.
3. Escalate to focused integration for auth, storage, trades, protocol, cross-client synchronization and other high-risk paths. Include negative cases, ownership and rollback.
4. Run one isolated stock-client/graphical acceptance scenario only when the change affects behavior that cannot be verified otherwise (rendering, animations, HUD, live scene transitions). Do **not** start repeated graphical sessions for backend-only changes. If graphical acceptance is necessary but unavailable, report it as **not verified**, not passed.
5. Run the complete `./gradlew testAll` only when the owner explicitly authorizes it. A large change, release or `VERSION` bump does not imply permission. Benchmarks and other expensive checks are opt-in.

Stop when the task's acceptance criteria pass. Avoid repeated successful suites, unrelated test coverage, speculative bug hunts and `clean` unless rebuilding from scratch is necessary.

## Build and test (JDK 25)

```sh
./gradlew build                  # DEFAULT: server JAR, WebUI + prepared content; no tests
./gradlew checkModuleGraph       # verify the seven-project dependency graph
./gradlew buildServer            # package the server, WebUI and unified content
./gradlew testUnit               # all standalone unit tests (not a focused filter)
./gradlew testUnit -PunitTests=SceneSimulationTest,MovementCollisionTest # focused compile/package + tests
./gradlew testIntegration        # all packaged integration tests
./gradlew testAll                # expensive full suite; only with explicit owner authorization
./gradlew testProcessCleanup     # focused cleanup integration task
./gradlew prepareContent         # offline source validation/copy; also checks exact duplicates
./gradlew prepareMaps
./gradlew checkContentDuplication # fail on unlisted exact-duplicate content files
./gradlew reportContentDuplication # advisory repeated-line and identical YAML subtree report
./gradlew refreshContentManifest # maintainer: republish content digests; keep owned.* upgrade history
./gradlew benchmark --args="--seconds 20 --instances 4 --clients 300" # explicit performance work only
```

### Running just the affected tests

Tortodrone's unit tests are standalone `main` programs, **not JUnit**. `./gradlew testUnit --tests ...` is not supported. Prefer `-PunitTests=SceneSimulationTest,MovementCollisionTest`; fully qualified names also work. Unknown, empty or ambiguous names fail instead of silently running zero tests. Without the property, `testUnit` still runs every unit program. Programs run sequentially in one JVM, report elapsed time and list every program's duration, slowest first; authentication, storage and rollback coverage is retained. A measured full run costs 1883 s of program time (31m23s, wall 31m26s); the ten slowest programs are 53% of it and `ContentMigrationTest` (348 s) plus `SpatialIndexDifferentialTest` (319 s) alone are 35%, so several programs bind a fixed port and cannot share a machine. `-PunitShard=2/4` therefore slices the gate by measured time, not by count: programs are packed longest-first into the lightest bin, which lands the four shards on 58/62/74/74 programs and 500/533/516/441 s of program time (measured on that machine; the packed estimate was 471 s each) against 31 minutes for the whole gate on one runner. Weights come from `scripts/tests/unit-timings.properties` (checked in, so CI and fresh checkouts balance without a prior run); `build/unit-timings.properties` overrides it per program after a local run, since `StandaloneTestSuite` records every duration. Copy the generated file over the checked-in one after re-measuring. Shards are deterministic and disjoint: only a whole-suite run rewrites the record, so the selection is a pure function of it and two runs of `-PunitShard=1/4` pick the same 58 programs; an out-of-range shard fails instead of running zero programs. Without a record the selection falls back to index modulo, which is still disjoint. `validateContent` and `prepareContent` declare their inputs and outputs, so an unchanged tree makes them `UP-TO-DATE` (about 30 s saved on every Java invocation) while a hand-edited deployment file still re-runs them; `checkContentDuplication` is stamped the same way. `testUnit` itself reuses `buildServer`, so it inherits that saving.

CI runs two jobs on pull requests and pushes to `main` (`.github/workflows/tests.yml`): a WebUI job that runs `node --test src/test/webui/*-test.mjs` (45 assertions, about one second, no build needed) and parses every frontend module with `node --check`, and four `testUnit` shards. Docs-only changes are skipped, and a newer push to the same ref cancels the older run. A version tag runs the single release workflow once, which executes `testIntegration` (including the portable archive check) before packaging (`.github/workflows/release.yml`) instead of starting a duplicate unit run. The Gradle `build` task itself stays test-free.

`build` packages the single server JAR, WebUI and prepared content. Unit and packaged WebUI/console integration tests use that same executable. `checkModuleGraph` runs inside `buildServer` and validates every extracted project's declared edges, including that `org.tortodrone.server` does not reference `org.tortodrone.web` directly; `checkBytecodeDependencies` then runs `jdeps` over the packaged JAR and rejects any package dependency outside the documented module graph, so a fully-qualified reference cannot hide an undeclared edge. Map preparation integration reuses compiled `BuildTools` instead of invoking Java's source compiler for each fixture operation.

Deployments default to `dist/`; set `-PdeploymentOutput=<path>` or `TORTODRONE_DEPLOYMENT=<path>` for build/test tasks and the helper tools to keep an existing deployment untouched. The JAR, frontend and prepared configuration/content go there, while Gradle compilation stays in `build/`. Test output redirection does not upgrade an existing deployment.

The bundled `StandaloneTestSuite` also accepts fully-qualified test classes directly. From the repository root (Linux/macOS):

```sh
./gradlew build testClasses
java --enable-native-access=ALL-UNNAMED \
  -cp 'dist/tortodrone.jar:build/classes/java/test' \
  org.tortodrone.support.StandaloneTestSuite \
  org.tortodrone.world.SceneCatalogTest \
  org.tortodrone.world.SceneSimulationTest
```

Windows PowerShell/CMD (classpath uses `;`):

```powershell
.\gradlew.bat build testClasses
java --enable-native-access=ALL-UNNAMED -cp "dist/tortodrone.jar;build/classes/java/test" org.tortodrone.support.StandaloneTestSuite org.tortodrone.world.SceneCatalogTest org.tortodrone.world.SceneSimulationTest
```

Replace the example classes with the specific tests for your change; do not run them all by default. This uses the same packaged JAR and compiled test output as the Gradle unit suite. Tests which need arguments or packaged servers have their own named Gradle integration tasks.


Windows: use `.\gradlew.bat`. The wrapper and `gradle/verification-metadata.xml` pin distribution/dependency integrity. First build needs Gradle/Maven/plugin downloads; cached inputs support `--offline`. `build` and the explicit test tasks **do not** run native stock graphical checks. Unit programs run sequentially in one JVM; packaged integration fixtures use separate processes. Test JVMs set `java.io.tmpdir` to `build/test-tmp`, so copied content fixtures stay off a small system tmpfs and `clean` reclaims anything a failed program leaves behind. A shared build-service slot serializes regression runs; don't run competing builds in the same checkout.

`runServer` operates on **real `dist/data/`** and is not a disposable test. `clean` removes generated JARs/scratch, but **preserves** `dist/data/`, `dist/content/` and legacy `dist/deps/`. If using headless Linux, `env -u DISPLAY ./gradlew build` is possible; it is not graphical acceptance.

## Test by change type

| Change | Default checks | Escalate only when needed |
| --- | --- | --- |
| Docs/comments/refactor with no behavior change | Link/diff checks; compile only if code was touched | None |
| Ordinary Java/content change | `build` + affected standalone tests | Related integration if behavior crosses services |
| Protocol, auth, storage, trades | Targeted positive/negative/ownership/rollback tests | Relevant packaged integration or stock-reader check |
| Scene or portal logic | Map/simulation tests | Stock scene enter/return or two-client check for changed transitions |
| Items/combat | Targeted catalog, damage/equipment tests | One isolated graphical test if modifying actual client-visible effects |
| WebUI | Focused HTTP/security/domain tests | Disposable HTTPS browser fixture |
| Performance/concurrency | Focused correctness/race checks | Benchmark only for explicit performance questions |
| Major cross-cutting change / release | Focused checks; full suite only with explicit owner authorization | Relevant stock-client acceptance |
| Documentation only | Diff and link/source review | No Java tests |

Stop **only test processes you started**, and report which checks were skipped, failed or unavailable. Use `git diff --check` before completion. Never claim graphical parity from a passing network fixture.

## Stock client compatibility

Useful checked-in Java tools (from repository root with a separate read-only game installation):

```sh
./gradlew build
java -cp dist/tortodrone.jar scripts/compat/CheckClientWorld.java "/path/to/Spiral Knights"
java -cp dist/tortodrone.jar scripts/compat/CheckCombatRendering.java "/path/to/Spiral Knights" /tmp/tortodrone-combat-check
java scripts/build/StockTools.java previews "/path/to/Spiral Knights"
```

`scripts/compat/` also contains narrower handshake, account, scene, portal, inspection, trade, item, emote, weapon, fire and protocol fixtures. Read each tool's source/usage before running it: some launch temporary servers and clients; some only inspect installed classes/configs. Probes in the unnamed package share `Harness.java` (assertions and native frame appends) and `NativeConfig.java` (installed-client config bootstrap); `java scripts/compat/SomeProbe.java` resolves those sibling sources automatically, and `StockTools` adds them to its explicit `javac` run. The exporter `scripts/build/StockTools.java` handles `scene`, `items`, `weapons`, `fires`, `fire-compact`, `equipment` and current source-maintainer scene/capture subcommands in read-only game input mode with a fresh output directory. `previews`/`items` require a built server JAR.

### Opening the real client for a graphical check

`scripts/graphical-test.sh` runs the **unmodified installed client** against a disposable server,
so it can prove things no network fixture can: that the stock client decodes our objects, renders
the scene and accepts our input. Every run creates its own account, preferences, home, tmp
directory and server, and the client is launched with `-Duser.home`, `-Djava.util.prefs.userRoot`
and `-Djava.io.tmpdir` pointing into that sandbox. The owner's deployment, saves and preferences
are never opened, so do not "helpfully" point it at real ones.

```sh
scripts/graphical-test.sh list                     # every scenario, one line each
scripts/graphical-test.sh explore 337              # load a scene by native scene id, drive movement
scripts/graphical-test.sh explore-interact 337     # ...then walk to the authored prop and interact
scripts/graphical-test.sh explore-exit 1           # ...then walk the collision route into an exit portal
scripts/graphical-test.sh playability              # Haven -> /training -> /haven smoke
```

`<scenario>` comes first; `explore`/`explore-interact`/`explore-exit` then take a numeric scene
id, then an optional game directory, then an output directory. The game directory defaults to
`$SPIRAL_KNIGHTS_DIR` or the Linux Steam library path; the output directory must not exist yet and
defaults to `/tmp/tortodrone-graphical-<scenario>-<timestamp>`. A run builds `dist/tortodrone.jar`
first unless `TORTODRONE_SKIP_BUILD=1` is set, and the deployment can be moved with
`TORTODRONE_DEPLOYMENT`.

**A display is required, and the client inherits the shell environment.** Two traps, both paid for:

- `DISPLAY` or `WAYLAND_DISPLAY` must be set, otherwise the script exits with "a display is
  required". The scenario runs windowed; only `manual` goes fullscreen.
- **Strip `LD_LIBRARY_PATH`.** An inherited `LD_LIBRARY_PATH` (an agent runtime or tool bundle
  exporting its own `_internal` directory, for example) puts foreign GL/AL libraries ahead of the
  client's own and the client dies at startup with `Couldn't create window` — which looks exactly
  like "no working GLX on this machine". It is not: check the display first with
  `env -u LD_LIBRARY_PATH glxinfo -B` (Mesa's `mesa-utils`), which should name a renderer and an
  OpenGL version, then prefix the run:

```sh
env -u LD_LIBRARY_PATH DISPLAY=:0 scripts/graphical-test.sh explore 337 "/path/to/Spiral Knights" /tmp/gfx-337
```

**Read the artifacts, not the exit code alone.** Each run writes `run.log` (script plus the full
fixture output), `session/client.log` (the stock client), `session/server.log` (the disposable
server) and `session/captures/` (screenshots). Success ends with
`RESULT PASS scenario=... exit=0`; a failure ends with `RESULT FAIL` and an exit status. When a
run fails, the client log is the authority on whether the *client* refused something: a
`ClassCastException` in a queued task, a `Failure reading streamable field` stack or a
`m.disconnected` logon window means our wire data is wrong, while an `AssertionError` naming the
harness's own helper (a route, a prompt, a capture) means the scenario could not finish its walk.
Both are worth reading; only the first is a client-visible defect.

Timeouts are generous, not fixed lengths — a scenario ends as soon as it asserts. Budget roughly
two minutes for `explore`, up to five for `explore-interact`, three to four for `playability` and
`rapid`, seven for `training` and up to twenty-five for the tutorial scenarios.

Prefer **one scenario at a time**: neighbouring runs share the Gradle build slot and the display,
and a second client window fights the first for focus (the stock client stops sampling input and
animation while unfocused), which stalls any scenario that walks or interacts. Two clients do fit
side by side (see `TORTODRONE_GFX_WINDOW` below) and are fine for long unattended loads, but check
the focus caveat before trusting a walk that happened in an unfocused window. Before starting
another, confirm the previous process is gone with `pgrep -fa CheckCombatRendering`. In a long agent turn, launch it detached and poll the artifacts
instead of blocking the session:

```sh
setsid nohup env -u LD_LIBRARY_PATH DISPLAY=:0 scripts/graphical-test.sh explore 337 \
  "/path/to/Spiral Knights" /tmp/gfx-337 > /tmp/gfx-337.log 2>&1 < /dev/null &
```

`manual` is the owner's interactive variant: disposable server, fullscreen client, auto-logged in,
ending when the game window is closed. Do not start it unattended. It also opens the server's log in
a terminal window — `alacritty`, else `foot`, `kitty` or `xterm`, overridable with
`TORTODRONE_MANUAL_TERMINAL` — so the server output is readable while you play:

```
MANUAL: server console in alacritty -t Tortodrone disposable server -e
```

That window only follows `session/server.log`. The server itself stays a child of the harness, so its
console is still the harness's stdin and the window closes with the session.

Every client the harness starts — an automated scenario, its peer, an opening reconnect, and the
owner's `manual` session — goes through `/home/n0rule/.local/bin/sk-nopad`, the same wrapper as the
owner's Steam launch option `sk-nopad %command%`; it hides the evdev devices GLFW would mistake for
controllers, so a hand-driven session and an automated run see the same input devices. Override the
path with `SK_NOPAD`. A run says which wrapper it used:

```
LAUNCH: client wrapper /home/n0rule/.local/bin/sk-nopad
```

A missing wrapper is reported (`LAUNCH: client wrapper missing at ...`) and the client starts
directly, which is fine for a headless check but drifts from the owner's runtime.

**Window size and position (`TORTODRONE_GFX_WINDOW`).** By default an automated run leaves the
window to the stock client, exactly like the first graphical runs: the client opens its own
windowed mode (its `ProjectXPrefs` default is 1024x600) and the compositor presents it as an
ordinary floating window. That is the setting to keep unless you need two runs side by side.

| Value | Window |
| --- | --- |
| unset or `default` | the stock client's own window; nothing is overridden or pinned |
| `left` | `max(1024, desktop/2)` x `max(600, desktop/2)` pinned at `0,0` |
| `right` | same size pinned at the top-right corner |
| `center` | same size, origin left to the window manager |
| `half` | half the desktop width at full height, pinned at `0,0` |
| `<w>x<h>` | exactly that size, origin left to the window manager |
| `<w>x<h>+<x>+<y>` | exactly that size and position, in desktop pixels |

Every explicit value also pins the size (`glfwSetWindowSizeLimits` min = max) so a tiling
compositor cannot stretch it and the run keeps the capture size it asked for; the default pins
nothing, which is why the client's window behaves like any other floating window there.

Below `1024x600` the client itself replaces the 3D view with `ui/hud_v2/interface_toosmall.dat`
("Window too small, please expand.") and draws no scene, so a capture from a smaller window is HUD
over black. `half` on a 1920-wide desktop lands under that limit; keep it for two windows at the
cost of the render, or use `left`/`right` at 1024 wide and accept a small overlap.

Every run states its geometry, so a capture's size is never a guess:

```
WINDOW: the stock client chooses its own window (TORTODRONE_GFX_WINDOW=default)
WINDOW: windowed=true window=930x996 pos=0,0 framebuffer=2400x1350
```

Those numbers are from one run on this desktop: with the default the client and the compositor
negotiate the window, so the size and even the framebuffer scale differ from machine to machine
(here the framebuffer is wider than the window). An explicit value logs
`WINDOW: requested <w>x<h> at <x>,<y> of <desktop> (TORTODRONE_GFX_WINDOW=...)` first.

A Wayland compositor is free to ignore a requested origin: under `niri` (this repo's desktop) a
floating X11 window is placed by the compositor and a tiled one is stretched to its column, so
trust the `pos=`/`window=` numbers rather than the request.

Two runs at once are still two isolated sessions, each with its own disposable account, server,
ports and output directory; give the second one its own `TORTODRONE_GFX_WINDOW=right` and its own
output directory, and expect the usual focus caveat below (only the focused client animates).

Opt-in knobs, all off by default: `TORTODRONE_GFX_TRACE=1` prints the `explore` scenario's
rendered-versus-authoritative drift every 250 ms, `TORTODRONE_GFX_LAG=<stallMs>:<intervalMs>[:<startDelayMs>]`
inserts a loopback stall proxy, `TORTODRONE_GFX_JFR=<file>` records a JFR profile of the client and
`TORTODRONE_GFX_INTERACTION_MESSAGE` pins the conversation an interaction scenario must open.
`TORTODRONE_GFX_WINDOW` overrides the client window geometry (see above) and is the one knob worth
setting when two runs share a desktop.

A passing scenario is the only evidence for "seen on screen". Do not describe a scene as visually
verified from content, codec or session tests, and do not claim a scenario passed without quoting
its `RESULT`/`PASS` line and the layer it proves.

No Gradle task compiles `scripts/compat/`: a probe is compiled when it is run, so one that stopped
matching the code is indistinguishable from a working one until someone needs it. Run
`java --class-path dist/tortodrone.jar scripts/build/StockTools.java probes-compile "/path/to/Spiral Knights"`
before trusting a probe in a report; it compiles each file on its own (they share simple names and
cannot be compiled together), prints the first errors of every stale file and exits non-zero.
Against the current installed client, 57 of the 92 probes compile. The other 35 call obfuscated
members that moved in the client build rather than server behaviour that regressed -- for example
`com.threerings.io.v.qe()` is now `ql()` and `com.threerings.presents.net.EventNotification.yj()` is
now `yn()` -- and some also call our own older API (`WorldSession.field`, `openingMissions(TownCatalog)`,
`SceneClock`). Re-mapping them is a per-client-update job; a probe file's presence is not evidence.

There is **no stock-client guild probe yet**. Guild state is covered at frame level (`GuildWireTest` pins the record and roster encoders) and through the WebUI service adapter, but nothing logs on as a knight, forms a guild and reads the record back through the stock `GuildObject` marshaller the way `HavenConnectionCheck` does for travel. Writing one needs the installed client's obfuscated guild service and object classes mapped first; do not add a probe that asserts against our own encoder and call it stock-client coverage.

**Stock reader/network acceptance ≠ graphical acceptance.** For a change to rendering, attachment composition, animation or transition readiness, one isolated unchanged-client graphical scenario may be necessary; for altered shared-instance behavior, test with two clients. This is **not** a default validation step for unrelated tasks. Use disposable endpoints, public keys, home/prefs/cache/temp/native extraction and test accounts; never patch the production launcher/client. Save and review screenshots or logs where the fixture provides them. Keep the game window focused; platform window-manager and input behaviors can invalidate short action captures.

Ready Room is client-local: it has no server place object, scene subscription or pawn.
Session party-event delivery must start at knight selection, not `enteredPlace`;
otherwise invitations can accumulate and disconnect the player on Return to Game.
`ReadyRoomSessionTest` covers invitation delivery before world entry, more than one
queue's worth of drained events, return/re-entry, worker cleanup and a live loopback
connection. `ReadyRoomCompatibility` is the narrow read-only stock-reader check for
the native move callback and cleared world/channel location; neither test proves visuals.

`CheckCombatRendering` uses a fresh output path, records logs/screenshots and exercises sword/gun/bomb controls and Haven↔Training travel. It does not verify every weapon, moving-target hits, full parties or general dungeon mechanics. Source-client binary/current wire observations matter more than an old 2011 marshaller ID table.

For a fast smoke of the paths unit tests cannot cover, run
`scripts/graphical-test.sh playability`. One disposable client logs in, enters Haven,
travels with the native `/training` command, renders the Training Hall actor kinds,
moves under server reconciliation, holds a native conversation, picks up and throws a
Vial, fires sword/gun/bomb once each with authoritative activity and projectile
checks, then returns with `/haven`. It fails on missing actor sprites, prediction
drift, native controller exceptions, a dead disposable server, or an incomplete
PASS. It takes a few minutes and is not a substitute for the focused scenarios when
a change touches one feature in depth.

`scripts/graphical-test.sh rapid` is the fastest single-client combat burst. It
starts from a `--seed-rapid` GM knight with every weapon family at maximum level,
requests Advanced Training scene 294 with the native move call as soon as the
login handshake settles (before the Haven pawn renders, with no command or walk),
equips six armor/shield pieces through the native item service, and sweeps
23 short sword/gun/bomb/shield/sprite actions with authoritative and rendered
activity checks. Quick sword/gun presses stay fast, while sword, gun and every bomb
family hold a real charge: an early bomb release only emits the stock invisible Dud,
so the specialized bombs would otherwise never explode. The sweep also shows three
battle sprites (one skill), relocates a Training Cube next to the entrance and
verifies a real native shield bump, without the `playability` walk, conversation and
vial phases. Its scene time is about a minute, but it shares login/build cost with
every scenario, so use it as the broad first check and follow up with a focused
scenario for depth.

Automated scenarios open a windowed client at half the desktop resolution (never
smaller than the stock 1024x600 minimum). The probe pins that size once on the
first tick so a tiling window manager cannot stretch the game across a full-height
tile; only `--manual` applies the desktop fullscreen mode. The first `WINDOW:` line
reports the size actually captured. A scenario window that is fullscreen letterboxes
its smaller game viewport with black bars, so treat that as a fixture failure rather
than a rendering result.

## WebUI verification

For client-artwork startup changes, run
`./gradlew testUnit -PunitTests=ClientArtworkSetupTest,ClientArtworkStartupTest,MonitoringTest,WebUiTest`.
These cover Steam discovery, path prompts/skips, single-pack reuse, unsafe paths,
measured progress, cancelled child cleanup, disabled-WebUI extraction bypass and real HTTP serving
using owned synthetic PNG fixtures. Windows paths/discovery are exercised on the
test host; that is not a Windows execution test.

A previous 0.39.62 Linux acceptance used a separately installed stock client to
export 5,035 unique images (9,341 item mappings, 120 Sprite mappings, 35 UI assets
and 28 symbols; seven unavailable item icons keep fallbacks). The complete pack
passed `assets-check.mjs` and was restored/served through a disposable packaged
server, including PNG hashes and MIME checks. No game window was launched, and
actual Windows extraction was not verified in that acceptance.

Version 0.40.10 Windows headless acceptance used the installed stock client's
current `be(Class)` / `kR()` configuration API and `gf(String)` resource-directory
setter to export 9,442 item mappings, 120 Sprite mappings and 35 UI assets; seven
unavailable item icons retained fallbacks. The generated pack passed hash/symbol
validation and packaged cache restoration in a disposable deployment. No game
window was launched and the installed client was read-only. The optional
`scripts/compat/WebUiAssetsCompatibility.java` regression compiles alongside
`WebUiAssetsExport.java` against the stock client classpath and built server JAR;
it checks the resource setter and synthetic typed, empty and missing groups
without installed resource loading or real preferences.

`./gradlew testUnit -PunitTests=WebIdentityStoreTest,WebUiTest,WebAdminServiceTest,ServerSettingsTest,MonitoringTest,CompanionInspectionTest` exercises disposable HTTP, credential and domain fixtures. `./gradlew integrationWebUi integrationConsole` verifies packaged first-run setup, WebUI identity management, console recovery while the listener is stopped and ordinary local administration. For browser acceptance, use a disposable deployment with explicitly configured direct HTTP or the same-host TLS proxy described in [Operations](operations.md#secure-webui-setup), never live player data. Frontend sources live in `frontend/`; `buildWebui` packages them beside the JAR, including custom `deploymentOutput`.

The framework-free WebUI uses shared components in `assets/components/`, page controllers in `assets/pages/`, and CSS tokens/layout/components/pages. A page mounts once; its `refresh` updates existing nodes. Polling refreshes are serialized at the page boundary, obsolete page reads are aborted, stale navigation results are discarded, and polling pauses in hidden tabs. Knight inspection probes revisions and live companion state every six seconds through `knight-state`, fetching the heavy profile only when its identity/revision changes; metric samples are collected server-side every five seconds with one hour of bounded in-memory retention. `MetricHistoryTest` covers retention and session counters. Knight tab filters and open Sprite details survive refreshes. Unsaved page and editor drafts require an explicit discard on navigation; stale revisions preserve drafts and disable saving. Console drafts and history remain in memory until sign-out. Catppuccin/Tortodrone theme, motion, clock, rows per page and polling frequency are the locally persisted UI preferences.

`node --test src/test/webui/*-test.mjs` checks visual News serialization against native optional-action rules, timestamp-based chart inspection across sampling gaps, stable table sorting with one value evaluation per row, admin mailing status/window serialization, keyed search and filter combinations, command-palette fuzzy scoring and ranking, CSV/JSON export quoting and formula neutralisation, preference coercion, that every route the server defines is named by the WebUI (read out of `AdminService.java`, `AdminHandler.java` and `AdminConsole.java`), and that the narrow-screen contract — card rows with `data-label`, hidden header row, 36 px touch targets and no `min-width` wider than 360 px — is still in the CSS. These modules import `frontend/assets/` and `frontend/admin/app/assets/` by relative path, so they resolve from the repository root without a build step or a tracked symlink. `docs/webui.md` documents the shell, pages, shortcuts, tables, exports and accessibility contract. For reusable browser regressions, copy `src/test/webui/acceptance.js` into a disposable fixture’s `webui/admin/app/assets/` directory, sign in there, then call `import('/admin/<secret>/assets/acceptance.js').then(m => m.run(group, {disposable: true, username, knight}))` in the browser for groups `navigation`, `gear`, `polish`, `news`, `grants`, `console` and `refresh`; run `pages` at desktop and mobile viewport widths. Use a fixture Knight with starter gear and an owned Sprite. The `polish` group additionally expects The Ban Stick at stored level 4 with Attack Speed 4, Beast Damage 4 and Charge Time 4 in weapon slot 6, and a live Celestial Orbitgun in slot 7; the five `legacy: reference-only` records cannot be granted, equipped or listed, so they cannot appear in a fixture at all. These checks edit gear, attach an accessory and publish generated test News images; never run them against owner data or package the test module. Copy `src/test/webui/refinements.js` beside the fixture’s `api.js` and call `run({disposable: true})` and `runTerminal({disposable: true})` for keyed stats, delayed/stale previews, Level/Heat precision, UV compatibility, terminal retention and scroll/focus checks. Copy `src/test/webui/shell.js` there and call `run({disposable: true})` at desktop and mobile widths for refresh recovery across navigation, Skip to content and mobile drawer dismissal/focus checks; this group needs only a signed-in fixture administrator. These use actual item definitions and a disposable loopback session. `node --check <module.js>` checks individual frontend modules without a build toolchain. Java sources in `modules/`, `src/test/java/` and `scripts/` are formatted by Spotless with palantir-java-format 2.103.0: `./gradlew spotlessApply` rewrites violations, `spotlessCheck` runs as part of `./gradlew build`, and the formatter is a build-only dependency that never ships. Frontend files keep their hand-written four-space style and need no formatter package; `node --check <module.js>` validates a module on its own.

`knight-state`, `knight-view`, `knights-all`, `catalogue`, `item`, `item-definitions`, `accessories`, `item-preview`, `guilds` and `guild` are read-only adapters over existing services. Level display is stored level + 1; Heat remains the native fraction. Gear draft validation, compatible UV choices and current/draft stats come from domain rules. `content/shared/presentation.yml` contains deduplicated native tooltip ratings, separate built-in bonuses, localized UV labels/ranks and Sprite skill/perk names. Regenerate read-only with `java scripts/build/StockTools.java webui-presentation "/path/to/Spiral Knights" content /tmp/fresh-presentation.json` and review the data before replacing the YAML (JSON syntax is valid YAML). Damage bars use the native depth-30 tooltip reference, not promised damage against every target. No client classes or artwork are embedded in this metadata. Raw data stays under Advanced. The shared gear editor keeps its controls and keyed stat rows mounted while previews update; maximum-level gear omits its Heat meter. UV rows use native labels and circular symbols, while built-in equipment bonuses use cyan. Console commands and live logs share one bounded terminal with common search, filtering, copy/export and scroll controls; the standalone Logs page remains available.

WebUI `equipment` uses the shared equip transaction, owned item/slot checks, unlock rules, bind-on-equip and current world revision. Grant-and-equip allocates and equips in the same SQLite transaction. Saved loadout snapshots remain unchanged. These administrative equipment operations require the account to be signed out: the account attachment lock prevents a login racing the write. Live Arsenal equipment changes remain game-owned and appear through the revision probe; WebUI explicitly refuses online equipment edits. `WebGearTest`, `NamedLoadoutsTest` and `InventoryExpiryTest` cover the affected paths. Accessories use the resolved item-ticket artwork. Sprite inspection exposes owned/selected state and the native icon tier; active deployment, follow state, shield and recharge come from the existing scene-owned companion. Stopped, disconnected, wrong-owner or changed-destination sessions expose no live state. Inspection never advances simulation or allocates an instance; offline selection does not imply deployment. `PetCombatTest` and `CompanionInspectionTest` cover these guards. News provides a visual three-slot editor (570×300, 280×190 twice), an advanced YAML editor, and PNG/JPEG uploads limited to 1 MiB, 128 library images and 32 MiB total. Saves retain schema validation, revisions and atomic publication; a listener restart publishes a changed pack selection.

Normal first-start hosting prepares missing artwork automatically; see [Operations](operations.md#first-start-webui-images). Use `--skip-client-assets` in isolated server fixtures that should not inspect a host client. The following manual preparation is for maintainer builds and optional optimization, and is read-only with respect to the client:

```sh
java scripts/build/StockTools.java webui-assets "/path/to/Spiral Knights" local/webui-assets
python scripts/OptimizeWebUiAssets.py local/webui-assets local/webui-assets-optimized
./gradlew build
```

The optional optimizer requires Pillow with WebP support. Appending a previous raw pack and its optimized pack reuses unchanged images after checking content hashes, image roles and optimization settings. The stock client's resolver and colorizer supply exact item/Sprite mappings; original HUD navigation/action icons, empty-slot category icons and Sprite skill icons are also exported; images are resized, content-hash deduplicated, and recorded in `manifest.json`. `buildWebui` overlays `local/webui-assets-optimized`, or an explicit `-PwebuiAssets=/prepared/path`, into `dist/webui/assets/game/`. Neither the client nor Python is required at runtime or for ordinary builds. The exported `symbols` map includes the native Trojan horse mark, HUD navigation/actions and category glyphs with their material-mask backing removed. SVG tinting makes them inherit the theme's link, brand or destructive ink from the control, including Battle Sprites and both themes. The complete images and manifest are copied into the deployment: neither the server machine nor the browser needs an installed client or the preparation directory. Copy the entire generated `webui/` beside the JAR. Clean source builds without a prepared pack retain source-owned outline navigation, a horse mark and item/UV fallbacks; client artwork remains outside Git. Prepared client artwork stays under ignored `local/`; do not commit it or redistribute it without the necessary rights. Run `node src/test/webui/assets-check.mjs /path/to/deployment/webui` against a copied deployment to verify all original images, native symbols and content hashes without a client installation. Copy `src/test/webui/icons.js` beside a disposable fixture’s `api.js` and call `run({disposable: true})` for native/fallback loading and theme inheritance; visually inspect both themes. Static modules and image/font MIME types remain confined to the symlink-free asset directory; hashed icons are cacheable, while private APIs remain uncached.

## Load testing

```sh
./gradlew benchmark --args="--session-only --clients 50,100,200,300"
./gradlew benchmark --args="--instances 4 --clients 300"
./gradlew benchmarkScenes --args=5000 # CPU/allocation comparison: Haven, Hall of Heroes, Training
```

Benchmarks copy packaged resources into disposable deployments, simulate clients/inputs and report connection/readiness, ping percentiles, memory/CPU and network traffic. Run on an otherwise idle host. Short local simulations do not establish WAN experience, long-term stability, rendering or full combat parity.

`benchmarkScenes` creates no accounts or sockets. It warms interaction, collision, entity advancement and snapshot paths, then prints microseconds and allocated bytes per operation. Compare the same iteration count/JVM/host; these figures do not measure graphical FPS or complete request latency. Decoded immutable actor references are shared, while collision poses and simulation state remain owned by each scene instance.

The 0.42.0 redesign's Phase 0 artefact digests, verified thread/lock inventory and wire-evidence list are recorded in [Baseline](baseline.md).

For a reported Haven dialog backlog, the focused stock scenario is:

```sh
java --enable-native-access=ALL-UNNAMED -Dtortodrone.deployment=/tmp/tortodrone-check \
  -cp /tmp/tortodrone-check/tortodrone.jar scripts/compat/CheckCombatRendering.java \
  "/path/to/Spiral Knights" /tmp/tortodrone-dialog-check --town-dialogs-only
```

This uses disposable accounts/preferences and performs twelve rapid native crafter open/close cycles, reporting each round trip and capturing the opened/closed window. The original client defaults to ten TCP messages/second; input and service calls share its FIFO. Previously the server sent the existing 100-message throttle update only when entering an interior. A fresh Town subscription now sends it before its scene snapshot, once per connection, so movement input does not accumulate ahead of NPC/crafting requests. `TownServicesSessionTest` guards initial publication and dialog ownership; `InteriorCompatibility` checks the throttle's native wire layout. Socket TCP_NODELAY also avoids delayed-ACK stalls for small responses.

The graphical harness can also inject reproducible transport lag for spike investigations: `TORTODRONE_GFX_LAG=<stallMs>:<intervalMs>[:<startDelayMs>]` inserts a loopback stall proxy in front of the disposable server, and `TORTODRONE_GFX_TRACE=1` prints the `explore` scenario's rendered-versus-last-authoritative trace every 250 ms. Both are opt-in; an unset run keeps the direct link and the usual PASS/FAIL output. A localhost stall only models delayed delivery, not packet loss or the client's own frame hitches.

## Editing, packaging and release hygiene

- Keep changes bounded; update tests for behavior and one canonical document for user-facing changes. Do not add a new milestone diary.
- New maps, missions, weapons and other content must not copy an existing file
  verbatim. Opt a map into `content/shared/mechanics.yml` when several maps need the
  same mechanic override, and keep only a genuine map-specific delta in its
  `mechanics.yml`. Reference a repeated loot reward body from
  `content/shared/loot/groups.yml` with `{shared: <name>}` instead of copying its
  group, and a repeated whole box body from `content/shared/loot/boxes.yml` when
  two IDs differ only by their readable item ID. `checkContentDuplication` fails
  unlisted copies; treat stale allowlist entries as removal work, not as
  permission for new duplication. Mission rows stay one row per imported native
  mission; their repeated sub-blocks (the standard `gate` requirement, empty reward
  lists, common grants) are import structure, not copied definitions. Do not factor
  them into shared bodies without updating all four mission importers, because a
  regeneration would reintroduce the copies.
- Do not commit installed game assets, third-party material without appropriate rights, private captures, secrets, `data/`, `build/` or `dist/`.
- Review `git status`, `git diff` and `git diff --check`; report **only tests actually run**, with failures and what remains unverified. Avoid repeated runs after passing checks without relevant changes.
- Bump `VERSION` only for deliberate behavioral releases. Release workflow tags must match `v<VERSION>`; CI tests/builds do not substitute for native graphical verification. See [Operations](operations.md).
- Third-party runtime/license metadata: `src/main/resources/THIRD-PARTY.md`, `src/main/resources/licenses/`, the `licenses/` release assembly and `gradle/verification-metadata.xml`. Inspect changes to pinned hashes carefully.

Unified content regressions are `resources.ContentManagerTest`, `resources.SharedMechanicsTest` and `resources.MigrationPackLoaderTest`; fixtures are generated in temporary directories from the unified defaults, never maintained as a second checked-in catalog. The focused graphical `--dialogue-only` mode selects another verified localized Konway line through disposable YAML, enters Training, records both nodes and closes the native dialog. Arbitrary literal messages and responses are rejected after the stock graphical scenario showed the client appending the knight name instead of decoding literals.

Economy/content regressions: `DepotStoreTest`, `DepotDefaultsTest`,
`DepotGateTest`, `DepotSupportTest`, `GearSupportTest`, `VitapodTest`, `AuctionParityTest`,
`SparseContentTest`
and the existing Town/featured/expiry/session tests use disposable SQLite state.
`SparseContentTest` compares all seven compiled scene/portal snapshots and the full
item catalog against pre-overhaul `0078b50` fingerprints. The focused stock
`--depot-only` fixture schedules a Silver Key discount and verifies its native
price fields, Specials, purchase debit/delivery and refused real-money billing.

Gameplay wire checks: `scripts/compat/GameplayCompatibility.java` reads loadout DSet
events, Arsenal entry keys/equipment policies, interaction icons, warp/invulnerability
deltas, conversation bundles and auction mail with the installed retail classes.
`ConfettiCompatibility.java` checks all fourteen original animation definitions and
their timestamp-seeded durations. These are read-only reader checks; visible blinking,
animation composition and live UI/travel behavior still require in-game acceptance.
