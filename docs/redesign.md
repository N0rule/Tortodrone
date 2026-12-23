# Redesign plan (0.42.0 architecture record)

> Historical record: this plan records the `0.42.0` redesign when storage was SQLite. Current storage is PostgreSQL; see [architecture.md](architecture.md#critical-identities-and-persistence).

Design and sequencing record for Tortodrone's `0.42.0` modular-monolith redesign: one process, one executable JAR, compile-time module boundaries, mission-owned content with shared assets in one place, a clean SQLite baseline, and measured concurrency. Phases 0–8 landed in `0.42.x`; Phase 9 (post-`0.42.0` gameplay systems) remains evidence-gated. Current behavior is defined by source, tests, and [architecture.md](architecture.md).

## Fixed constraints

1. `./gradlew build` produces exactly one deployable JAR: `dist/tortodrone.jar` beside `config/`, `content/`, `webui/`, and `plugins/`.
2. Runtime state stays in `data/` beside the JAR; Gradle `clean` never touches runtime state.
3. Hosting stays headless: local console, optional player portal at `/`, and secret-path admin WebUI at `/admin/<secret>/`.
4. Native wire layouts, service IDs, method IDs, and callbacks stay exact.
5. Authenticated ownership, leases, revisions, and GM checks stay authoritative.
6. SQLite writes stay atomic; durable state commits before world events publish.
7. Scene instances own simulation state; client input is intent, not position.
8. No new network or database I/O inside a scene tick or scene/storage lock. Existing commit-under-lock paths are bounded and tested.
9. The runtime reads only project-owned formats; client assets, captures, and decompiled code never ship.
10. Verification stays focused: targeted `testUnit` runs and one graphical scenario only for client-visible changes (`testAll` only with owner approval).

## Packaging and single-JAR rules

Shadow (`com.gradleup.shadow`) merges application classes and runtime dependencies into one reproducible `dist/tortodrone.jar` (~15–16 MiB) with a `Main-Class` manifest.

- **Guardrails:** keep the dependency set small (Shadow merges `META-INF/services`); never enable `minimize()` (breaks SQLite JDBC, JLine, and reflective services); keep one classpath class loader without JPMS `module-info.class`; keep existing licence packaging (`LICENSE`, `NOTICE`, `THIRD-PARTY.md`, `docs/licenses/`) intact.
- **Build assertion:** `./gradlew clean build` followed by `find dist -maxdepth 1 -name '*.jar'` yields exactly `dist/tortodrone.jar`.

| Rejected alternative | Reason |
| --- | --- |
| Distribution with `lib/` | Breaks the single-JAR contract and allows partial updates. |
| Bootstrap JAR downloading dependencies | Adds startup network dependency, version drift, and air-gap breakage. |
| `Class-Path` manifest entries | Still multi-file with fragile relative paths. |
| `jlink` / `jpackage` | Bundles platform-specific JDKs and complicates updates. |
| Framework boot loader | Unnecessary complexity over Shadow. |

## Module graph and boundaries

Seven Gradle projects under `modules/` (root project `tortodrone` carries `:app`) shade into `dist/tortodrone.jar`, enforced by `checkModuleGraph` and `checkBytecodeDependencies`:

```text
:app      -> all                                  packaging, composition root, release tasks
:server   -> gameplay, protocol, world, content, core   lifecycle, sessions, console, WebUI, News, artwork
:gameplay -> world, content, core                 persistence, transactions, application services
:world    -> content, core                        scene templates, instances, simulation, collision, portals
:protocol -> core                                 handshake, decoder, per-feature wire codecs
:content  -> core                                 YAML/JSON schemas, loaders, validation, catalog snapshots
:core     -> none                                 kernel, pure domain models, view contracts, WireTypes
```

**Cycles removed:** `protocol → world/storage/town` (replaced with `:core` views), `storage → protocol`, `resources → world` (`MapYaml` no longer calls `SceneEntities`), `world → protocol` (`WireTypes` moved to `:core`), `resources/world → config/news` (`ServerSettings`/`NewsCatalog` moved to `:core`), and `server ↔ web` (`server` composes WebUI via `WebFrontend`/`WebIdentities` SPI; `checkModuleGraph` forbids direct `server → web` edges).

## God-class and store splits (landed)

- **Codec split:** `SessionCodec` (formerly 1,980 lines) is a facade over per-feature codecs sharing one `WireContext` plus `SceneDeltaTemplate` for reusable fan-out frames. Byte parity is pinned by synthetic cross-feature golden `SessionWireGoldenTest` and per-codec `SessionCodecFeaturesTest`.
- **Core facades:**
  - `WorldSession` → `SessionRuntime`, `SessionInvocationRouter`, `SessionResponder`, `SessionDirectory`, `SessionPresence`, `SessionLog`, `SessionPublications`, `SessionRefresh`, `SessionProfilePublisher`, `ClientDiagnostics`, and feature handlers.
  - `SceneEntities` / `SceneSimulation` / `SceneMembership` → shared entity model, `SceneCollisions`, `SceneCallbacks`, `MovementSystem`, `CombatSystem`, `StatusSystem`, `PortalSystem`, `ElevatorSystem`, `SnapshotBuilder`, `SceneClock`, `SceneTickMetrics`, and `MemberLoadout`.
  - `Database` → transaction/schema owner + `AccountRepository`, `RosterRepository`, `WorldRepository`, `AdministrationRepository`, `PreferenceRepository`, and `StorageTelemetry`.
  - `CharacterStore` → roster facade returning `:core` models + `CharacterServices`, `KnightStorage`, `KnightIdentity`.
- **Store & codec splits:** `TownStore` (composes `SpriteStore`, `CraftStore`, `GearStore`, `ShopStore`, `GiftWrapStore`, `CustomizeStore`, `UpgradeStore`, `UseStore`, `AdminStore`, `RenameStore`, `TownLedger`, `TownSchema`), `GuildStore` (`GuildHallStore`, `GuildMembershipStore`, `GuildSettingsStore`, `GuildLogStore`, `GuildSchema`), `DepotStore`/`DepotSchema`, `WorldProfiles`/`WorldSchema`, `AuctionHouse`/`TownMail`, `SceneActions`/`SceneActionRunner`, `MonsterCatalog`/`MonsterCatalogReader`, `MailCampaignStore`/`StaffMail`, `WireWriter`/`ItemWire`/`GateWire`, `HandshakeCodec`/`HandshakeWire`, `ClientArtworkSetup`/`ArtworkExporter`, `ServerSettings`/`ServerSettingsReader`, `StarterCatalog`/`StarterCatalogReader`, and runtime/codec splits for `MapCollision`, `FireCatalog`, `WeaponCatalog`, `EquipmentCatalog`, `SceneCatalog`, `SceneContent`, `TownCatalog`, `ScenePortals`, `BoxCatalog`, and `SceneCollision`.
- **Reserved Phase 9 skeletons:** `gameplay/mission/{objective,prestige,gateconversation,missiontest}`, `world/arcade`, `gameplay/guildhall`, `gameplay/pvp`, `gameplay/events`, `gameplay/lairs` (each with `package-info.java` and matching `content/systems/<name>/README.md`). `gameplay/achievements` implements verified client predicates while keeping unverified counters evidence-gated.

## Concurrency and lock-order contract

- **Lock order:** `session registry -> party -> scene -> entity collections`, with storage acquired outside all of them except the named bounded commit paths. `LockOrder` instruments the `control`, `registry`, `character`, and `output` monitors; scene/storage acquisitions are enforced by review.
- **Bounded commit-under-lock paths (landed):** `TownStore.revive`, `TownStore.useItem`, and `OpeningMissionStore.completeUnderLock` execute via `Database.writeBounded` with a **1 s** queue-wait budget (if not yet started on expiration, the task is removed before opening a connection; once started, the caller waits for the real outcome to preserve commit-before-publish; covered by `BoundedWriteTest`, `SparkRevivalTest`, `SceneItemUseTest`, `MissionFloorSessionTest`). No new commit-under-lock paths may be added.
- **Runtime model:**
  - **Storage:** one platform writer and four platform readers shared by game and admin (no JDBC on virtual threads; no second `Database` instance on the same file).
  - **Connections & output:** virtual threads for sessions; per-session `SessionOutput` bounded to **64 frames / 4 MiB** with optional-frame dropping when over budget and a **5 s** sustained-overflow disconnect.
  - **Scenes:** explicit `SceneScheduler` with bounded platform workers, one serial lane per scene (parallel across scenes only), fixed **50 ms** cadence, cap of **256** active scenes, fixed tick order (movement, status, combat, portals, elevators, immutable snapshot capture), release-before-publish, scene failure eviction/recycle, and 64-bit wrap-safe `SceneClock`.
  - **Shutdown:** stop accept → stop scene ticks → drain deliveries with deadline → checkpoint WAL → close database → exit.
- **Measurements & budgets:** recorded in [Phase 4 concurrency measurements](baseline.md#phase-4-concurrency-measurements).

## Content v2 layout

Existing shared roots (`items/`, `loot/`, `maps/`, `monsters/`, `town/`, `shared/`, `_internal/`) stayed in place. Missions moved to per-mission folders plus shared catalog tables:

- `content/missions/<mission-id>/`: required `mission.yml` (id must match folder `[a-z][a-z0-9_]{0,127}`), optional `grants.yml`, `comlink.yml`, `route.yml` (and reserved `objectives.yml` once backed by wire evidence). Shared scenes are referenced by ID, never copied.
- `content/shared/missions/{groups.yml, properties.yml}` for shared mission data.
- `content/systems/<system>/README.md` for reserved post-`0.42.0` systems (no empty YAML with invented fields).
- **Strict layout refusal:** no flat `.yml` files directly under `content/missions/`, no unknown files/folders, and no format marker. All four mission importers share `scripts/content/mission_layout.py` (`--check` and atomic staging/writes). `_internal/default-source.properties` remains per-file so one edited mission triggers one file conflict.
- **Playable routes policy:** advertise and play only routes backed by shipped floors and complete lobby-to-level wedge chains (never claim all 108 rank missions are playable).

## Database baseline and migrations

`0.42.0` introduced a clean SQLite baseline marked with a fixed project `PRAGMA application_id` and `user_version = 1` (pre-`0.42.0` schema 18 databases are never auto-migrated):

| Database state | Behavior |
| --- | --- |
| Empty file, no marker | Initialize baseline (`application_id` + `user_version`). |
| Marker present, `user_version` = current | Open. |
| Marker present, `user_version` < current | Back up (`VACUUM INTO`) under deployment lock, run ordered versioned migrations with `foreign_keys=OFF` + `foreign_key_check` in one transaction. |
| Marker present, `user_version` > current | Refuse (downgrade). |
| Marker present, invalid/zero version | Refuse untouched. |
| No marker (non-empty) or unknown `application_id` | Refuse untouched (pre-`0.42.0` or foreign DB). |

- **Schema & operations:** all game tables are `STRICT` (`metadata.value` is `ANY` for text receipts + integer counters; `data/webui.sqlite` keeps its own identity schema); `PRAGMA foreign_keys=ON` per connection; `inventory_items` is one row per instance; all foreign keys and lookup columns are indexed; inventory expiry runs on its own 30 s daemon rather than on every write; explicit SQLite pragmas (`synchronous`, `wal_autocheckpoint`, `journal_size_limit`, `cache_size`, `busy_timeout`), checkpoint scheduler, WAL-size alarm, and online `backup` (`VACUUM INTO`).

## Phase summary

| Phase | Scope | Outcome |
| --- | --- | --- |
| 0. Baseline | Artefact digests, tick/DB/queue baselines, thread/lock inventory, wire evidence list | Complete ([baseline.md](baseline.md)) |
| 1. Content v2 | Mission folders, `shared/missions/`, recursive reader, offline converter, importer `--check`/atomic writes, reserved `systems/` + `package-info.java` | Landed |
| 2. Mission runtime | Wire evidence, `shadow_beast` playable route, mission bar, room progress (`visited`), settle-once, `mission` graphical scenario | Landed (`objectives.yml` live progress remains evidence-gated) |
| 3. Cycle breaking | Shared models/`WireTypes`/`ServerSettings`/`NewsCatalog` to `:core`; break `protocol`, `storage`, `resources`, `world`, and `server ↔ web` cycles | Landed |
| 4. Concurrency contract | `LockOrder` instrumentation, `writeBounded`, platform storage executor, single writer, byte/frame output budget, `SceneScheduler`, `SceneClock`, measurements | Landed ([baseline.md](baseline.md#phase-4-concurrency-measurements)) |
| 5. Persistence reset | `0.42.0` baseline marker, `STRICT` schema, repositories, versioned `SchemaMigrations`, `VACUUM INTO` backup, refused-schema fixtures | Landed (now at schema 5) |
| 6. Module extraction | Seven Gradle modules + `checkModuleGraph` / `checkBytecodeDependencies`, single shaded JAR | Landed |
| 7. Session & codec split | `WireContext`, cross-feature synthetic golden, router/handlers, `WorldSession` facade, per-feature codecs | Landed |
| 8. Cutover | Ship v2 content, remove superseded compatibility paths, update canonical docs, release `0.42.0` | Landed |
| 9. Post-`0.42.0` systems | Arcade, guild hall, PvP, events, Shadow Lairs, remaining achievement counters | Evidence-gated (see [baseline.md](baseline.md)) |

## Non-goals

- Rewriting simulation before profiling proves it necessary, or splitting one scene tick across threads.
- Migrating standalone `main` tests to JUnit for its own sake.
- Adding a second database, message broker, service mesh, or desktop admin UI.
- Inventing packets, quests, rewards, dialogue, or mechanics without stock evidence, or copying another server's implementation.
