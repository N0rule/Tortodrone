# Phase 0 baseline (0.42.0 redesign)

> Historical record: measurements and SQLite details below describe the `0.42.0`-era releases. Current storage is PostgreSQL; see [architecture.md](architecture.md#critical-identities-and-persistence).

Fixed measurement and wire-evidence reference for the `0.42.0` redesign. Phase 0 rows record the pre-`0.42.0` starting point (`VERSION` `0.41.16`, commit `3e8f15d3be10e7b59d27e11b5bdbcc845339c7c6`, recorded 2026-11-21); the persistence reset is documented in [architecture.md](architecture.md#main-components) and Phase 4 post-redesign measurements appear below.

- **Phase 0 host/JDK:** Temurin OpenJDK 25.0.5, Linux 7.3.5 x86_64, Intel i5-8250U (4 cores / 8 threads), 15 GiB RAM.
- Tick, DB, and town/session runs used the test-only `LoadBenchmark` `enter` repair (live instance OID from `moveSucceeded` callback 3 rather than a derived template ID, matching `ReadyRoomSessionTest`).

## Phase 0 artefacts

| Item | Value |
| --- | --- |
| `content/` files / bytes | 485 tracked files / 112,609,511 bytes |
| `content/` tree SHA-256 | `8f421b751a94917fae7601e2ee61f26dc86ddc0377799bf969d4e8aa659a7737` |
| `dist/tortodrone.jar` bytes | 15,780,467 (1 JAR at `dist/` depth 1) |
| `dist/tortodrone.jar` SHA-256 | `8e4cc15474749375e7e48e83710f34804caf2c755733cbce9e6ba02b0b14debb` |

## Phase 0 tick, queue, and database baselines

### Scene hot-path microbenchmark (`./gradlew benchmarkScenes --args=10000`, pass 2)

| Scene (actors) | interaction | collision | advance | snapshot |
| --- | --- | --- | --- | --- |
| 1 Haven (43) | 4.23 µs / 469 B | 1.73 µs / 233 B | 15.52 µs / 4,986 B | 10.19 µs / 11,424 B |
| 318 (25) | 2.49 µs / 42 B | 1.41 µs / 232 B | 10.78 µs / 3,128 B | 3.35 µs / 5,160 B |
| 294 (218) | 1.99 µs / 346 B | 10.82 µs / 964 B | 65.24 µs / 22,981 B | 17.13 µs / 42,024 B |

Live tick work sampled via WebUI `/api/status` during 16-client town runs (2 instances × 8 players, 256-sample window, work time only — pre-Phase-4 scheduler re-armed after return):
- 30 s run: p50 `0.414 / 0.420 ms`, p99 `0.739 / 0.735 ms`
- 20 s run: p50 `0.92 / 0.92 ms`, p99 `18.5 / 25.2 ms`

### LoadBenchmark baselines (`--seconds 20 --clients 16`, `-Xmx512m`)

```text
clients,workload,seconds,ready,completed,failed,login_p95_ms,ping_p50_ms,ping_p95_ms,ping_p99_ms,ping_samples,deltas_per_client_s,input_frames,downstream_mib,server_cpu_cores,server_peak_rss_mib,server_peak_threads,instances,xmx
16,session,20,16,16,0,2308.01,0.86,1.24,2.07,320,0.00,0,0.01,0.08,1083.73,67,1,512m
16,town,20,16,16,0,2475.81,0.35,0.76,3.09,320,19.66,3136,2.48,0.37,1004.00,84,2,512m
16,town,20,16,16,0,2706.17,0.44,1.08,4.11,320,19.65,3120,2.48,0.36,1103.04,83,2,512m
```

- Login p95 (~2.3–2.7 s) is dominated by 600,000-iteration PBKDF2 password verification.
- `SessionOutput` bounds: **64 frames / 4 MiB** per session (`ArrayDeque`), optional updates skipped before encoding while over budget (at most one already-encoding frame may exceed 4 MiB), reliable overflow fails the session, sustained 5 s over-budget disconnects (`SessionOutputBudgetTest`). `SceneDelivery` bounds: 16 activity records, 64 party events with overflow flags.

### Database counters during 16-client town runs (pre-0.42.0 schema 18, WAL, `busy_timeout=5000`)

| Run | Operations | ≥100 ms | Max | Failures | Rollbacks |
| --- | --- | --- | --- | --- | --- |
| 20 s, 16 clients (end of run) | 2,090 | 1 | 151 ms | 0 | 0 |
| 30 s, 16 clients (during load) | 2,625 | 2 | 140 ms | 0 | 0 |

Pre-0.42.0 gaps resolved in Phases 4–5: two separate `Database` instances (game + admin), inherited SQLite pragma defaults, and `InventoryExpiry.prune` running on every write (moved to its own 30 s `InventoryExpiry` daemon).

## Thread and lock inventory (Phase 0 snapshot)

| Thread / executor | Count | Kind | Owner and bounds |
| --- | --- | --- | --- |
| `ServerMain` | 1 | platform | Accept loop; semaphore capped at `max-clients` (default 16) |
| `Client-<id>` | per connection | platform | `ClientConnections`; joined on shutdown (5 s deadline) |
| `<Client>-Output` | per session | platform | `SessionOutput`; drains 64-frame / 4 MiB queue |
| `SceneDelivery-<oid>` | per selected session | virtual | `WorldSession.deliverPublications`; awaited up to 1 s on release |
| `Scene-<oid>` | per active scene | virtual | Phase 0 per-scene 50 ms scheduled executor (replaced by `SceneScheduler` in Phase 4) |
| `ServerConsole` | 1 | platform | Local terminal command reader |
| `AccountSessions` | 1 | platform daemon | 250 ms auth-revision watcher |
| `WorldStateRefresh` | 0–1 | platform daemon | 250 ms batched world/social poller |
| `AuctionExpiry` / `InventoryExpiry` | 1 each | platform daemon | 30 s auction/mail and inventory expiry sweeps |
| `HTTP-*` | 4–16 | platform pool | Shared News/WebUI listener (64-slot queue, `AbortPolicy`) |
| `webui-metrics` | 0–1 | platform daemon | 5 s metric sampler (1 h retention) |

| Lock owner | Mechanism | Notes |
| --- | --- | --- |
| `ServerControl` | monitor | Lifecycle state, listener, console, resource snapshot |
| `SessionRegistry` | `ConcurrentHashMap` + `LongAdder` | Lock-free immutable snapshots |
| `AccountStore` | monitor + per-account lock | Login/takeover serialization |
| `CharacterStore` | monitor | Roster I/O; listeners only enqueue bounded frames |
| `WorldSession` | session + `publications` monitors | Session state and delivery mailbox (`SessionOutput` has its own monitor) |
| `SceneRegistry` / `PartyRegistry` | one monitor each | Instance/OID allocation; party membership & bounded solo-gate/revive calls |
| `SceneSimulation` | monitor per instance | Tick, entities, snapshot capture; publication runs after release |
| `Database` / `ServerLog` | `server.lock` file lock / monitor | WAL `busy_timeout=5000`; bounded log rotation |

## Wire evidence and oracle inventory

Evidence rule: `scripts/compat/` oracles inspect installed client classes read-only; test fixtures are synthetic and sanitized; no captures, assets, or decompiled files are committed.

| Area | Source / oracle and status |
| --- | --- |
| MissionObject, settlement, rank/prestige, comlink panels | `MissionProtocolCompatibility.java` (`enumPolicy=ORDINAL`; 12 First Contact B / Welcome to Haven panels verified) |
| Objectives (`Objective`, `ObjectiveConfig.Simple`, `Persistence`) | `ObjectiveCompatibility.java` (serialization verified; live objective progress packets still unverified) |
| Mission catalog, requirements, rewards, conversations | `OpeningMissionCompatibility.java` |
| Interior party, gate summary, Dungeoneer deltas | `InteriorCompatibility.java`, `PartyCompatibility.java`, `TestWire` |
| Terrain/floor/platform elevation & entrances | `SceneFloorCompatibility.java` (`getFloorZ` parity) |
| Tutorial floors & Haven handoff | `TutorialFloorCompatibility.java` |
| Opening gate & lobby wedge chain | `OpeningGateCompatibility.java`. Only `shadow_beast` (lobby 351; floors 380, 382, 384) has a complete chain; `ancient_generator` (351→337) is bypassed by the direct opening gate; `choose_your_sprite`/`laboratory_visit` (30893) and `hall_of_heroes_4` (318) are lobby-only. |
| Exchange draw | `ExchangeCompatibility.java` |
| Mission bar (`PlayerObject.objectives`) | `KnightCodec.objectives`, `MissionRouteSessionTest`, `mission` graphical scenario (`o.<missionId>` via `ObjectiveConfig.getText()`) |
| Gate map & party config | `WireWriter.missionGate`, `PartyCodec.party` (`actualGateId`, `actualFloor`, invite/restriction flags), `MissionFloorSessionTest` |
| Reward wheel | No separate mission reward wheel class exists in the installed client (only `GateSummary$Wheel`; mission completion uses ordered `MissionCompleteDialogInfo.rewards`). Nothing invented. |
| Room progress (`LevelPartyObject.visited`) | Per-tile fog-of-war revealed around packed tile `Coord` (`PartyCodec.party` + `PartyObject$ModifyIntSet`), verified by `MissionRouteSessionTest` and `mission` graphical scenario |
| Cross-feature golden stream | `SessionWireGoldenTest`: 5,246 bytes across shared `WireContext`, `sha256=b15cbffe653e52765f8485db975568355156d5d2fdbc51f5440626d731045fc0` |

## Phase 4 concurrency measurements

Recorded 2026-11-22 on Linux/amd64, 8 logical CPUs, Temurin OpenJDK 25.0.5+8-LTS (`ConcurrencyMeasurementTest` standalone over a 2 s window with 8 players in Haven 1 and Interior 380 plus concurrent owner-checked `BEGIN IMMEDIATE` SQLite writes; `LoadBenchmark` over real TCP at `-Xmx512m` and `-Xmx1g`).

### Scene tick and publication (8 players, 2 s window)

| Measurement (µs unless noted) | Haven, 512m | Haven, 1g | Interior 380, 512m | Interior 380, 1g |
| --- | --- | --- | --- | --- |
| Scene ticks | 38 | 38 | 38 | 38 |
| Lock wait p50 / p99 | 0.3 / 0.4 | 0.2 / 0.5 | 0.2 / 0.4 | 0.3 / 0.4 |
| Tick work p50 / p99 / max | 762.6 / 17,275.1 / 17,275.1 | 909.5 / 14,914.8 / 14,914.8 | 1,474.6 / 4,747.4 / 4,747.4 | 1,503.0 / 4,746.1 / 4,746.1 |
| Publication p50 / p99 | 395.4 / 8,145.2 | 477.5 / 6,211.5 | 518.8 / 920.1 | 522.6 / 869.5 |
| Delivery p50 / p99 / max | 2.3 / 9.8 / 9.8 | 2.9 / 6.1 / 6.1 | 2.1 / 7.3 / 7.3 | 2.3 / 7.7 / 7.7 |
| Cadence lateness p50 / p99 / max (ms) | 0.0 / 0.0 / 0.0 | 0.0 / 0.0 / 0.0 | — | — |
| Scheduler overruns | 0 | 0 | 0 | 0 |

*(p99 equals max in the 38-tick window; the single outlier is the first cold JIT/class-loading tick.)*

### Storage writer, slow-reader output, and runtime accounting

| Storage & runtime measurement | 512m | 1g |
| --- | --- | --- |
| 200 serial writes / 200 reads avg | 833.8 / 801.4 µs | 915.7 / 847.9 µs |
| Transaction duration p50 / p99 | 694 / 844 µs | 697 / 1,109 µs |
| Ops / ≥100 ms / failures / rollbacks / max | 606 / 1 / 0 / 0 / 141 ms | 606 / 1 / 0 / 0 / 132 ms |
| `SQLITE_BUSY` errors | 0 | 0 |
| Expiry sweeps / avg cost | 401 / 54.3 µs | 401 / 54.2 µs |
| WAL bytes before checkpoint / checkpoint time | 0 / 1.3 ms | 0 / 1.3 ms |
| Resting platform threads / peak | 15 / 20 | 15 / 20 |
| Virtual-thread carrier parallelism | 8 | 8 |
| Snapshot allocation per call | 16,912 B | 16,912 B |
| GC collections / time | 93 / 1,121 ms | 48 / 846 ms |
| Scheduler shutdown drain | 0.5 ms | 0.4 ms |

*(The lone ≥100 ms op is initial schema creation. `SessionOutputBudgetTest` with 100 queued 4 KiB optional frames against a blocked writer retains 65 frames / 262,144 B peak, drops 35 before encoding, and leaves 0 B heap delta after fixture collection.)*

### 16-client TCP load (town movement, 2 instances, 20 s)

```text
clients,workload,seconds,ready,completed,failed,login_p95_ms,ping_p50_ms,ping_p95_ms,ping_p99_ms,ping_samples,deltas_per_client_s,input_frames,downstream_mib,server_cpu_cores,server_peak_rss_mib,server_peak_threads,instances,xmx
16,town,20,16,16,0,2664.74,0.44,0.83,2.21,320,19.70,3136,2.49,0.30,867.02,94,2,512m
16,town,20,16,16,0,2035.91,0.34,0.74,3.87,320,19.63,3104,2.48,0.30,1546.31,99,2,1g
16,town,20,16,16,0,2903.97,0.34,2.99,5.72,320,19.68,3152,2.48,0.39,1441.68,98,2,1g
```

### Acceptance budgets (host reference)

| Area | Budget | Measured |
| --- | --- | --- |
| Scene tick work p99 | ≤ 25 ms | 4.7–17.3 ms |
| Snapshot publication p99 / delivery p99 | ≤ 10 ms / ≤ 10 ms | 0.9–8.1 ms / ≤ 9.8 µs |
| Cadence lateness p99 / overruns | ≤ 50 ms / 0 | 0 ms / 0 |
| Storage transaction p99 / `SQLITE_BUSY` | ≤ 100 ms / 0 | 0.8–1.1 ms / 0 |
| Expiry sweep avg / WAL checkpoint / residual WAL | ≤ 1 ms / ≤ 100 ms / 0 B | 54 µs / 1.3 ms / 0 B |
| Per-session queue / slow-reader disconnect | 64 frames, 4 MiB / 5 s | enforced in code |
| Shutdown drain | ≤ 2 s | ≤ 0.5 ms |
| 16-client login p95 / failures | ≤ 5 s / 0 | 2.0–2.9 s / 0 |
| 16-client CPU / RSS at 1g | ≤ 1 core / ≤ 1.6 GiB | 0.30–0.39 cores / 1.4–1.5 GiB |

*(Revive, owned-item use, and elevator settlement are verified functionally by focused session tests rather than scripted in `LoadBenchmark`.)*

## Refresh procedure

Run only when intentionally replacing the baseline, not per change:

```sh
./gradlew build
./gradlew benchmarkScenes --args=10000
./gradlew benchmark --args="--seconds 20 --clients 16 --session-only"
./gradlew benchmark --args="--seconds 20 --clients 16 --instances 2"
(cd content && find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum)
sha256sum dist/tortodrone.jar
```

Run `ConcurrencyMeasurementTest` separately to refresh the scene-lane, storage, and thread series.
