# Server architecture and invariants

Tortodrone is a **Java 25**, clean-room server for the unmodified Spiral Knights client. This documents the **implemented** architecture and invariants; see [Content](content.md) for authored data and limits, and `VERSION` for the current release.

## Main components

| Responsibility | Current source |
| --- | --- |
| Listener, lifecycle, console, metrics/logging | `server/{Server,ServerControl,ServerConsole,ServerOptions,ServerLog,ConsoleInput,ConsoleHelp}`, `server/network/NetworkMetrics` |
| Login & session orchestration | `server/network/{SecureHandshake,ClientSession,CharacterHandler,WorldSession,SessionRuntime,SessionDirectory,SessionInvocationRouter,SessionResponder,SessionOutput,SessionPresence,SessionPublications,SessionRefresh,SessionProfilePublisher,SessionLog,WorldStatePoller}` and per-feature handlers |
| Framing, class tables & codecs | `protocol/{HandshakeCodec,HandshakeWire,SessionDecoder,WireContext,WireWriter,SceneActorWire,ItemWire,GateWire,SessionCodec,SceneDeltaTemplate}` and per-feature codecs (`Bootstrap`, `Social`, `Mission`, `Knight`, `Trade`, `Town`, `Party`, `Scene`, `Guild`) |
| Auth, accounts & knights | `account/`, `character/` |
| Persistence, items, town & trades | `storage/` (`Database`, `StorageEngine`, `PostgresStorage`, `StorageConfig`, `SchemaMigrations`, `Account`/`Roster`/`World`/`Administration`/`Preference` repositories, `WorldProfiles`, `TradeTransfer`, town stores) |
| Scenes, movement & simulation | `world/{SceneRegistry,SceneSimulation,TownMovement,SceneEntities}`, `content/resources/{SceneCatalog,SceneCatalogLoader}`, `core/world/{CollisionMap,SceneContent,SceneContentLoader,SceneCollision,SceneCollisionCodec,ScenePortals,ScenePortalCodec,SceneActions,SceneActionRunner}` |
| Combat & effects | `world/{SceneWeapons,SceneShots,Pose}`, `core/world/{KnightCombat,WeaponCatalog,EquipmentCatalog,FireCatalog}` |
| Unified content loading | `resources/{ContentManager,ContentRegistry}` |
| Browser portal & admin WebUI | `web/{AdminHandler,AdminService,PlayerApi,WebIdentityStore}` |

The packaged JAR and WebUI run without an installed game client. `status` reports indexed map/item counts, live scene instances (without loading unvisited map bodies), outbound counters, and scene scheduler cadence (active lanes, late ticks, overruns, lateness p50/p99/max).

## Module graph

Seven Gradle projects shade into one executable `dist/tortodrone.jar` (root `:app` composes the six subprojects under `modules/`). `implementation` edges stay private and are enforced by `checkModuleGraph` and bytecode `jdeps` (`checkBytecodeDependencies`):

```text
:app      -> :core :content :protocol :world :gameplay :server
:server   -> :gameplay :protocol :world :content :core
:gameplay -> :world :content :core
:world    -> :content :core
:protocol -> :core
:content  -> :core
:core     -> none
```

Package placement: `gameplay` holds `account`, `character`, `storage`, and `gameplay`; `server` holds `server` (including `NewsServer`) and `web`; `core` holds shared models (`core.loot`, `core.town`, `core.world.SceneClock`, `NewsCatalog`).

## Critical identities and persistence

| ID | Scope |
| --- | --- |
| Account | Persistent login and permissions owner |
| Account-local roster ID | Knight slot within one account, **not** globally unique |
| Global world/knight ID | Persistent character identity and actor ownership |
| Stock item definition ID/config | Catalogue identity, distinct from saved item-instance ID |
| Scene template ID | Authored map layout and metadata |
| Scene runtime instance / OID | Live place/object identity, **not** persistent scene ID |
| Connection/session ID | Transient network identity |

- **Session leases & authorization:** one authenticated connection owns an account lease. A valid login can take over an earlier session; a failed login never invalidates one. Re-check auth revisions and GM roles at every mutation/transaction boundary; never trust caller-supplied IDs alone.
- **PostgreSQL schema & baseline:** all durable state lives in one PostgreSQL schema (`storage-schema`, default `tortodrone`). `storage-mode` picks the server: `local` (default) starts the PostgreSQL binaries bundled in the JAR under `data/postgres/` and provisions a private role/database on loopback; `external` connects through `storage-url`/`storage-username`/`storage-password` in `config/server.yml`. `TORTODRONE_STORAGE_*` overrides them and always forces external mode. The schema baseline is **1**, created under `pg_advisory_lock` and marked by `metadata('application','tortodrone')` plus a `schema_migrations` row. Data directories used by tests derive an isolated `td_<hash>` schema from their path. Missing-marker, unknown, or newer schemas are refused untouched; pre-PostgreSQL SQLite files are unsupported. Schema changes add ordered `SchemaMigrations` entries and run in one transaction.
- **PostgreSQL runtime settings:** one serialized platform writer plus a bounded lazy connection pool (`storage-connections`, default 8, range 2–64; connections open on demand) and four reader threads. Every write is a short JDBC transaction with `search_path` pinned to the deployment schema. A session-level `pg_try_advisory_lock` marks the running deployment and refuses a second server on the same schema. `backup` runs `pg_dump --format=custom --schema=<schema>` (set `TORTODRONE_PG_DUMP` when the binary is not on `PATH`).
- **Expiry & identity separation:** inventory expiry runs on a 30 s daemon outside session/scene locks (reads hide already-expired rows; pollers trigger sweeps when due). WebUI identities, audit records, and settings live in the same schema (`WebIdentityStore`) but stay logically separate from game accounts, with per-remote-address throttling on login/setup (loopback behind a TLS proxy, so proxies must also rate-limit).
- **Commit-before-publish & teardown:** multi-owner transfers use `BEGIN IMMEDIATE` and identity/revision checks; durable commits always precede event publication. After a knight rename, publishers stop before output drains outside locks. Shutdown closes handlers/sockets before tearing down storage, logger, and deployment lock. Persistent keys survive upgrades.

## Lock order and concurrency

Monitor acquisition follows one strict order:

`ServerControl` (control) → `SceneRegistry` (registry) → scene simulation → `CharacterStore` (character) → `SessionOutput` (output) → storage.

`LockOrder` checks control, registry, character, and output monitors at runtime; scene and storage edges are enforced by review.

Storage is acquired outside all runtime monitors **except** five named commit-under-lock paths that hold the scene/party lock so departure or competing mutations cannot race payment:

- solo spark-revive payment;
- owned-item use;
- solo floor settlement;
- solo elevator settlement;
- party solo-gate and party revive transactions.

The storage-reaching paths (`TownStore.revive`, `TownStore.useItem`, `OpeningMissionStore.completeUnderLock`) call `Database.writeBounded` (1 s queue-wait budget before refusing; never abandons a started transaction). No new commit-under-lock path may be added.

- **Scene scheduling:** a bounded platform carrier pool drives one serial lane per scene at a fixed 50 ms cadence with no burst catch-up (overruns are counted and skipped, never ticked concurrently). Active-scene admission is atomic; a tick failure stops only that lane, recycles private interiors, and closes affected sessions safely. Towns shard by `worldId` across the map's authored `instances` count.
- **Outbound delivery:** `SessionOutput` enforces frame and byte budgets. Reliable state frames are never dropped; optional scene/effect frames skip before encoding when behind, and sustained overflow disconnects the reader. Budget checks and encoding share one lock so registered codec mappings are never lost. Encoding runs on the session's delivery worker and socket I/O on its output thread — never on a scene lane.
- **Storage executors:** PostgreSQL uses one dedicated platform writer and a small platform reader pool; JDBC enters only through repositories. Shutdown stops accept, stops scene lanes, drains handlers/delivery workers against deadlines, releases the deployment lock, closes storage, and finally closes the logger.

## Wire correctness

`SessionCodec` fronts per-feature codecs sharing one `WireContext` per connection so class and string-intern tables stay connection-global (`SessionWireGoldenTest` and `SessionCodecFeaturesTest` pin streams byte-for-byte). `SessionInvocationRouter` dispatches through an ordered claim chain; handlers write only via `SessionResponder`.

- **Narya/Presents fidelity:** incoming and outgoing class/enum/string tables are directional and per connection. Incoming frames cap at 64 KiB; outbound frames at 1 MiB. Decoders enforce depth/count/whitelist bounds and never load peer-specified classes or trust unknown enum ordinals.
- **Service & method IDs:** service handles are bootstrap-assigned per session; method IDs, argument layouts, and callbacks must be verified against the installed client (`javap`), not historical tables. For example, F3 `ActorSpawner` is admin method 49 (`ConfigReference`, ally boolean, `ConfirmMarshaller`).
- **Authentication & Steam clients:** preserve `ProjectXAuthResponseData.ident = null` for normal logins. Because a Steam-initialized client offers account conversion unless its adopted `authName` starts with `steam:`, Tortodrone reports Steam clients as `steam:<accountId>` (keeping normal username/password auth), registers the partner steam service inertly, answers unacknowledged reports (`[int]`, `[boolean]`), and returns native failures for purchase/profile/invite calls. Platform-ticket logins receive a clean rejected `AuthResponse` explaining that normal credentials are required.
- **Fail closed:** valid decoding does not prove gameplay support; unsupported calls return native failure callbacks instead of disconnecting.

## World, simulation, and feature boundaries

- **Scenes & movement:** `SceneCatalog` indexes maps lazily; `SceneRegistry` assigns each live instance a distinct OID and `SceneSimulation`. Clients send facing/activity/input intent, never authoritative coordinates. Movement mirrors the stock client's prediction: the resolved endpoint is accepted when native geometry penetration is absent, without a swept floor gate. Portal travel resets old subscriptions and baselines. Each 50 ms tick produces an immutable snapshot; town baselines encode once into a reusable `SceneDeltaTemplate` materialized with each recipient's per-connection symbols.
- **Training & revives:** Training uses `LevelPartyObject`. Emergency Revive shares one charge per membership/level; subsequent deaths expose native Spark of Life. Cooperative Spark payment pins party/scene membership across the storage commit. Player hit activity `276` lasts 500 ms without clearing queued input (keeping 1000 ms hit protection). Passive status resistance excludes shields; heal pads reuse the health-capsule effect and paid revives use `Player/Spark Rez`.
- **Town services & items:** town stations use generation-bound dialogs and placed interaction shapes. Arsenal zones publish equipment policies (levels require a zone; towns/Training allow ordinary changes). Inventory operations: Trash is `ItemMarshaller` method 1 (refuses permanent/equipped), Wrap/Unwrap are 16/14 (durable `GiftBoxItem` contents survive transfer/auction/mail), Use is 15. Recipe Use removes one item and sends `EntryAddedEvent` before confirming (never replacing the recipes `DSet` first).
- **Depot, Billing & Missions:** Supply Depot requires an inert `BillingMarshaller` registration even for crown/energy purchases; real-money buy methods 1/2 return `BillingResponseCode.ERROR` (-1) and account/other methods fail natively (`BillingCompatibility` pins installed methods 6/7/8). `MissionMarshaller` splits across `MissionHandler` (1 rank exchange, 2 start gate after 7 preview, 3 start/comlink, 8 craft intent no-op, 9 expansion refusal) and `DepotHandler` (4/5 list, 6 quote, 10 quoted buy). `securing_camp` forces travel to Rescue Camp 217 for Rhendon and `first_contact_b` forces travel to Camp 218 to open its arrival comlink; unavailable cards answer actionable refusal text instead of `m.internal_error`. Method 8 (Watch campaign operation info) stays empty because Tortodrone has no Watch gates.
- **Combat & projectiles:** weapon projectiles own simulation clocks, bounded timers, and fuse-expiry detonations; burst sword charges emit trail bombs every 100 ms; Pulsars advance to their explosive second stage (using the stock 1 s default maturation timer); Alchemer bounces use an observed relative fan; Fire Pot torches clean up at 6 s with damage/status bounded to their 4 s lifetime. Native lasers (Seraphynx Ray of Light) publish an endpoint clamped by the first solid terrain or scene entity; Starlink/Ghostlink chain destruction lands after that update, reproducing the official one-block endpoint staircase (10.0, 11.0, 12.0, then full length). Fire catalogue v4 resolves depth-0/MEDIUM damage scales, same-type damage accumulation, shield push-back graphs (1500 ms cooldown), and shield bash sweep (0.60 ahead, radius 0.67, armed at `550/attackSpeed` ms, per-status 1 s cooloff). Stripped shard spreads, arbitrary conditions, weapon self-status, Sealed Sword table spawns, and full item-level scaling remain incomplete.
- **Progression & parties:** mission rank, subrank, and prestige persist in namespaced metadata (default Recruit 1-1, 0 prestige); rank grants verified gear-eligibility bits without inventing mission receipts. Ordinary helms/armor/shields fit costume slots 3/4/15 with no combat stats. `partyOid` is published only when it changes (and in towns so invites work; never in Ready Room) because re-sending an unchanged value makes `PartyDirector` resubscribe and break HUD listeners.
- **Polling & trading:** `WorldStatePoller` batches revision/balance checks outside locks; trades enforce synchronous revision/owner checks and atomic bilateral transfer.

## Implemented vs. missing gameplay

**Supported / partial:** Haven towns and supported interiors, persistent inventory/consumables/instant/spawn-actor/lift items, authored equipment/combat, Training parties and friend travel, shops/crafting/forge/Depot/Auction House/Exchange, mail, trading, inspection, chat/emotes, stock mission catalogue with mission bar/gate map and the Shadow Beast route, guilds (formation, roster with `last_session`, invites, ranks, `GuildLogPage` record, energy well, expansions, upkeep, theme/environment storage), and console/WebUI administration.

**Not implemented:** guild hall scenes/editor/storage/shop (hall scene IDs stay 0), general dungeon mission routes/live objective progress, random vendor rotations, Forge bonus probabilities, general PvP matchmaking (teams, scoring, Lockdown classes), and Arcade play. Imported content never proves gameplay support.

## Source-of-truth and dependency hygiene

`build.gradle.kts` configures Java 25 and packaging; dependency digests are pinned in `gradle/verification-metadata.xml`. Legal notices live in `src/main/resources/THIRD-PARTY.md` and `src/main/resources/licenses/`. Content compilation resolves YAML and native bindings into immutable snapshots at startup; pack dependency resolution exists only in offline migration. Keep captures, client assets, `data/`, and `dist/` out of Git.
