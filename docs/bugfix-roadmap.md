# Bug-report roadmap

Status, architecture rules, and refusal record for the 2026-11-27 bug report (baseline `3818f093`, `0.44.3`). The original common cause — `SceneContentExport` dropping native handler chains (`TableSpawn`, `Interaction`, `Reference` stations, `Intersection`, `Shutdown` loot sizes, `ActorChat`, `Bullet` actions, and button/trap state actions) — is closed for all shapes with stock evidence. Remaining open items are explicitly refused on missing stock data or await an owner decision.

## Status

| # | Reported bug | State |
| --- | --- | --- |
| 1 | Scuttlebots attack to the right | Fixed (`3818f093`) |
| 2 | Retrodes rarely move, charge spam | Fixed (`3818f093`) |
| 3 | No speech bubbles on mission maps | Phase 3 mechanism landed (`13ae0a82`, `f62f4b0c`); refused on content — no bundled floor places a chat-bearing actor |
| 4 | Thrown pots fly to map bottom | Fixed, Phase 5 (`e5f60a53`; `collision.bin` v3 tile elevation; `ThrownLiftFloorTest`, not seen on screen) |
| 5 | Bomb Shell behaves like a statue | Fixed, Phase 5 (`d9ba48f6`, `14b1c9ee`, `eb3104af`; `BombShellLandTest` + graphical `explore-shell 337`) |
| 6 | Dust Bunnies stationary | Fixed (`3818f093`) |
| 7 | Health boxes always small hearts | Fixed (`3818f093`) |
| 8 | No spawn VFX | Phase 3 (`e5c16fe2`: wave/`/spawn` monsters carry native stats & start in creation activity 3; `particle/fx_spawn_monster` model refused) |
| 9 | Spike wall re-seals, softlock | Phase 4 open: closing trigger identified (entry 3317 `Player Enter/Spawn Activate` → close `door 1b`), but re-opening handlers at 3473 have stripped native signal names (refused) |
| 10 | Pre-placed coins not pickable | Phase 1: claim path tested (`ScenePickupClaimsTest`); no floor-level end-to-end check |
| 11 | ~99% of enemies drop no loot | Fixed, Phase 1 (`45b93ded`; `MonsterLootSizeTest`) |
| 12 | Heat Bubbles jerky | Open decision 1: no such actor exists in the installed client or `content/` |
| 13 | Green treasure boxes inert | Fixed, Phase 1 (`cfe6b92b`; `LootTableTest`) |
| 14 | Enemy aggro radius too small | Fixed (`3818f093`) |
| 15 | Recon modules not interactable | Fixed, Phase 2 (`01f6aa49`, `8252bca5`; graphical `explore-interact 384`) |
| 16 | WebUI blocks forced equipment | Fixed (`3818f093`) |
| 17 | Camera stuck after Razwog cutscene | Phase 3 (`9356dc1a`: `CutsceneCameraReturnTest` pinned; view unverified on screen) |
| 18 | Ironclaw rockets dead, boxes missing | Fixed, Phase 5 (`428d6a6c`, `eb3104af`; `RocketBlockRocketsTest` + graphical `explore-rocket 320`) |
| 19 | Stop Rockets button dead | Phase 4 (`bd6d2e7b`; `RocketBlockButtonTest`; rockets themselves fixed in #18) |
| 20 | Cog toggle walls dead | Phase 4 refused: client strips both toggle stateActions and wall signal names |
| 21 | Snipes and Lab Slime Pet inert | Phase 2 refused in part: `Agent.behavior` has 0 configs; Snipes needs staged Haven re-import; Lab Slime Pet is not in any bundled map |
| 22 | Haven always instance 10 | Fixed, Phase 6 (`74da26c4`, `SceneInstanceIdTest`); sharding policy is Open decision 2 |
| 23 | Mission Lobby non-functional | Fixed, Phase 6 (`3ca254fb`, `6eb9e9d1`; `MissionLobbyConsoleTest`, `MissionRouteSessionTest`, `MissionFloorSessionTest`; not seen on screen) |
| 24 | Wildwoods bushes indestructible | Fixed, Phase 4 (`1e2d6427`; `WildwoodsShrubTest` + graphical `explore-break 380`) |
| 25 | Wildwoods thorns, Snarbolax, no spawns | Fixed in part, Phase 7 (`f32a010f`, `9e52f496`; thickets, monster spawns, Snarbolax boss via `WildwoodsThornsTest`/`WildwoodsSpawnTest`; not seen on screen). Refused: Snarbolax Rush `Bullet`, `Snarbolax Loot` compound table, one null `spawnTable` |
| 26 | Mineral crystals drop nothing | Fixed, Phase 1 (`MineralTest`, `LootTableTest`; carry/lift/drop not seen on screen) |

## Phase summary

| Phase | State |
| --- | --- |
| 0. Deterministic imports | Done (`c58130e6`…`ed0e0fd9`): runtime `TableSpawn` rolls, deterministic YAML/field ordering, `scripts/check-map-import-determinism.sh` |
| 0b. External audits | Scene census done (`scripts/content/scene-census.py`: 468 distinct IDs in 2,003 captures, 19 bundled, 449 missing); box-rate & constant-divergence audits need citation decision |
| 1. Loot | Done for monsters, treasure blocks and mineral deposits (`cfe6b92b`…`66d0fc11`; #26) |
| 2. Interaction & NPCs | Done for prop interaction and recon modules (`01f6aa49`, `8252bca5`); `Agent.behavior` and `CreateItem` refused |
| 3. Presentation | `ActorChat`, cutscene camera return, and monster spawn stats/activity 3 landed; spawn particle model refused; visuals unverified |
| 4. Map mechanics | `Block/Breakable/*` family rule, One-Time buttons, Stop Rockets landed; cog walls refused (#20); spike seal trigger named (#9) |
| 5. Items & projectiles | `collision.bin` v3 elevation (#4), Bomb Shell (#5), and rocket block `Bullet` (#18) landed; Heat Bubble open (#12) |
| 6. Town & lobby | Allocated template OIDs (#22; sharding open), Mission Lobby stations & `mission` console (#23) |
| 7. Gloaming Wildwoods | Bramble placeable hazards, depth-band `ActivateMonster` spawns, Snarbolax boss (#25); 3 refusals |
| 8. Legacy items | 5 server-only configs flagged `legacy: reference-only`, hidden & refused; custom `DiskgunPolicy` retired (`366e6bf9`, `9042ca64`) |
| 9. Scene coverage | 2 batches imported (`terminal_1` 327, `jigsaw_valley_the_jade_tangle` 376); 3 refused, 4 deferred; graphical checks unverified |

## Content layering and diagnosis checklist

**Maps are placements; behavior is shared.** Never duplicate drop tables, damage policies, or conversation text per map:
- `content/maps/<type>/<name>/`: placements, portals, NPC bindings, scene tags/timers, and floor `depth` (`map.yml`).
- `content/monsters/catalog.json`: global monster stats and `loot: small|medium|large`.
- `content/loot/`: shared `monster.yml`, `blocks.yml`, `pickups.yml`, `minerals.yml` using depth bands rather than depth-0 collapses.
- `content/_internal/provenance/actor-rules.properties`: shared per-config or family (`actor.<prefix>*.field`) restores keyed by native client config name.

**Diagnosis order for "works here, not there":**
1. Missing shared rule in `actor-rules.properties`.
2. Different native configs or dropped handlers between maps (compare `native/import-report.txt`).
3. Missing floor `depth` (defaults to depth 0).
4. Missing runtime kind (`TableSpawn`, `Bullet`, `ActorChat`, etc.).

## Graphical verification and 2026-11-28 wire fixes

Clearing an inherited `LD_LIBRARY_PATH` resolves client GL launch on Linux (see [Development](development.md#opening-the-real-client-for-a-graphical-check)). The first real graphical runs exposed and fixed two wire bugs:
1. **Place OID collision:** town place OID `1` collided with `ServerObject` OID `1` (`ClassCastException` in the client cache). Template places now allocate from `7` upward (1–6 reserved for server/config/invocation/exchange/mission/love-test objects).
2. **Config-object field order:** `FireCatalogExport` sorted reflected fields alphabetically instead of declaration order, scrambling `TagConfig` (`derived` vs `tags`). Fixed in `5a57d92a` and re-imported across 11 maps (`ancient_generator`, `jigsaw_valley_the_jade_tangle`, 3 `shadow_wildwoods_*`, `terminal_1`, `ironclaw_assembly`, `ironclaw_workshop`, `rescue_camp_state_2`, `crash_site`, `mission_lobby`), preserving each map's `shared` opt-in list (including `"mechanics"`).
   - **8 maps not re-imported:** `bazaar`/`hall_of_heroes` (`OpenShop` scene action), `haven` (`OpenExchange`), and `advanced_training` (ambiguous `Heavy Statue` lift land action) stop at exporter refusals; `laboratory`, `arcade`, `garrison`, and `rescue_camp` carry `ContentPresentation.compact` enrichments not yet reproducible per single map (measured declaration-ordered or absent on embedded config arrays).

**Verified on screen (`scripts/graphical-test.sh`):**
- `explore-exit` passes on all 7 portal maps: `1` (Haven→445), `2` (Bazaar→1), `3` (Arcade→1), `445` (Garrison→1), `30893` (Laboratory→445), `318` (Hall of Heroes→445), `294` (Advanced Training→1).
- `explore` (load + free movement, 0.00 drift) passes on `337`, `398`, `320`, `324`, `351`, `218`.
- Feature scenarios pass on screen: `explore-interact 384` (Codex Snarbolax conversation), `explore-break 380` (Wildwoods shrub break), `explore-shell 337` (Bomb Shell throw + bullet spawn), `explore-rocket 320` (rocket block `Bullet` delivery).
- All other Phase 2–9 items are verified at content/codec/simulation level only.

## Phase notes and refusals

### Phase 0 & 0b notes
- Three independent nondeterminism sources fixed: startup `TableSpawn` sampling (`c58130e6`), `Map.of` iteration order in `Yaml.write` (`6a79c2c7`), and reflected field order (`d54b49d4`, then declaration order `5a57d92a`). Item-returning crown tables still use a fixed-seed sample until an item-table kind exists.
- Fresh imports emit a map-local `mechanics.yml` restating shared `gear.*`/`status.*` rows; do not commit it.
- External audit gaps still open (pending citation rules for external research notes): validating 243 box pools against `box-drop-rates.tsv` and auditing 70 confirmed / 32 contested constant divergences. Note: KnightWire evidence bundles carry 17 presents-level classes (values/packet shapes only; no drop odds or NPC rows).

### Phase 1 notes
- **Landed:** `LootTableTest` pins every loot node shape plus six broken green boxes on a bundled floor; `MonsterLootSizeTest` proves sized monster drops and empty drops for unsized types; `TableSpawnPerMember` pays one claim per active member. Floors re-imported with recorded depth: `ancient_generator` (1), `ironclaw_assembly` (15), `shadow_wildwoods_path` (5), `shadow_wildwoods_ruins` (6), `shadow_wildwoods_snarbolax` (7).
- **Landed — mineral deposits (#26):** `content/loot/minerals.yml` states the native node → `Treasure/Mineral/<Theme> Deposit` → `Mineral/Dungeon/<Theme> Deposit 1..4` ladder directly, and `LootCatalog.Mineral.roll` repeats the `ItemDepthWeightConfig` draw (rarity weights interpolated by floor depth, 1/2/4/6 counts). A broken node spawns the standing `Mineral/Base` actor, a lift equips its `ItemConfig$MetaMineral` in slot 5 through the session carry (not a durable row), accepted damage tosses the native `Decaying` actor one `Toss Distance` ahead, and the elevator grants `Mineral/Inventory/<Theme>` inside the settlement transaction on both first and replay receipts. `MineralTest` and `LootTableTest` cover the catalogue, spawn, lift/toss/decay, slot-5 model and transaction paths; the client visuals are not verified on screen.
- **Unproven:** #10 (`ScenePickupClaimsTest` covers the claim path, not an end-to-end pre-placed floor coin).

### Phase 2 notes
- **Landed:** `ProjectXHandlerConfig$Interaction` binds prop interactions (`SceneInteraction` entries for `PlaceableConfig$Prop` like recon modules) to `StartConversation` and `SetObjective`. Fixed `SceneEntities.controllerCommand` NPE on commandless interaction props (`8252bca5`, `SceneInteractionTest`).
- **Refused:**
  - `ActorConfig$Agent.behavior` (#21): installed client has **0** `behavior` configs (`behavior = null` on all 54 Agent configs); wander/follow stays restricted to existing `actor-rules.properties` entries.
  - Snipes (#21): dialogue exists (`Haven/Strangers/Snipes`), but re-importing `haven` would overwrite shipped town content until Haven is staged cleanly.
  - Lab Slime Pet (#21): does not appear in any bundled scene or actor config (owner must specify scene/name).
  - `CreateItem` and scene-level station/conditional interaction actions stay reported in `import-report.txt`.

### Phase 3 notes
- **Landed:** `ActorChat` (`Feedback/Actor Chat` → `ActorChatEffect`, ordinal `BalloonStyle`); `CutsceneCameraReturnTest` pins Ancient Generator's 6 `Environment/Stateful Camera` actors and `Set Tag` `next` return; `MonsterSpawnStatsTest` pins full native stats and creation activity `3` across all 222 supported monster types.
- **Refused:** No bundled map places any of the 3 stock `ActorChat` NPCs (`Impostoclaus, Dungeon`; `Arkus, End`; `Scorcher, End`). `rsrc/particle/fx_spawn_monster.dat` is a `ModelConfig` with no `EffectConfig` referencing it.

### Phase 4 notes
- **Landed:** whole-family `actor.<prefix>*.field` rules (`Block/Breakable/*` → `damage-action=destroy`, never overriding exported actions like Beast Dens hives); `Dynamic/Switch/Button` One-Time family (`button-once` + `state.1.signal/tag`) stopping Ironclaw's `rocketblock 1a` traps (`RocketBlockButtonTest`). `UseEnergy` on Bodyguard devices is kept inert.
- **Refused / open:**
  - Cog toggle walls (#20): `Toggle` switch `stateActions` are stripped no-ops with no tags, and `Wall Base` `SignalStart` handler names are stripped.
  - Spike seal (#9): entry `3317` (`Player Enter/Spawn Activate`) closes `door 1b`, but re-opening handlers at `3473` have stripped native signal names; landing close-only would create a guaranteed softlock. Never alter `SceneTick`'s retained-actor `remaining` predicate (`SceneActionsTest`).
  - *(Wildwoods thorns were initially mis-searched under actors in Phase 4 and fixed as placeables in Phase 7.)*

### Phase 5 notes
- **Landed:** `collision.bin` v3 stores per-floor tile elevation (`player.elevation-scale: 0.5` in `shared/combat.yml`; v1/v2 default to 0; `ThrownLiftFloorTest`); lift `SignalStart` land actions enable `Bomb Shell` → `Bomb Shell (Bullet)` while pots keep `land-action=engine` (`BombShellLandTest`); `TrapState` `state.<ordinal>.action` enables Ironclaw rocket block launches (`RocketBlockRocketsTest`).
- **Skipped (#12 Heat Bubble):** No matching actor exists among the 5,434 actor config paths in `rsrc/config/actor.dat` (only Shield Bubble, Bubble Shield, Help Bubble).

### Phase 6 notes
- **Landed:** `SceneRegistry` allocates template OIDs from `7..139` (keeping `1..6` reserved, `140..499` interiors, `640..999` interior parties, `1000+` client objects; `SceneInstanceIdTest`). Mission Lobby (351) binds `HandlerConfig$Reference` station kinds (`OpenShop`, `OpenCrafter`) and `ForceClientAction` `mission` console via shared `InteractionState.CONTROLLER_COMMANDS` (`MissionLobbyConsoleTest`). `Lobby Vendor` keeps one seeded `Treasure/Mission/Items` sample.

### Phase 7 notes
- **Landed:** `Dynamic/Hazards/Bramble thicket/*` placeables export as `SceneHazard` regions (depth-0 `Hazard Base -20` = 5.0 damage, refractory 0 → per-tick; `WildwoodsThornsTest`). `ActivateMonster` resolves `DepthListEntry` (verified against client `list.ew(depth)`), `RandomEntry`, and `TableEntry` roots across Path (41), Ruins (46), and Lair (1 — `Snarbolax` boss via `Trigger/Repeat Action` `spawn boss`; `WildwoodsSpawnTest`).
- **Refused:** `Snarbolax, Rush` (`DungeonActorConfig$Bullet` via `SpawnActor` on `SignalStart` — no scene-triggered bullet path), `Treasure/Monster/Beast/Snarbolax Loot` (`CompoundEntry` root not in table model), and Path entry `1358` (null `spawnTable` in cached scene).

### Phase 8 notes
- **Landed:** 5 server-only configs (`Fiery Diskgun`, `Static Diskgun`, `Celestial Orbitgun (OLD)`, `Overcharged Mixmaster (OLD)`, `Amputator (Calibur)`) carry YAML-only `legacy: reference-only` (kept outside `ItemCatalog.Entry` so `catalog-baseline.json` digest stays pinned), hidden from search/WebUI and refused by `ItemCatalog.require` (`LegacyItemGapTest`, `LegacyItemPolicyTest`). Custom `DiskgunPolicy` pierce/remap retired (`9042ca64`).

### Phase 9 notes
- **Zone ownership rule:** `zone-name` comes from the scene's own `ProjectXSceneConfig.name` (`%dungeon:m.<id>`). `zone-id` is a server allocation derived as `ZoneUtil.qualifyZoneId(2, levelId)` from the reference `deployed-levels.tsv` row naming that scene as `defaultSceneId` (Haven sub-areas keep Haven zone `1`; historical exceptions on `ancient_generator`/`crash_site` are not copied). Scenes without a `levels` row are refused.
- **Imported batches (both determinism- and census-verified; graphical checks unverified):**
  1. `terminal_1` (scene 327, v367, zone `33554551`, level 119, depth 0): 7 actors, no untracked report leaves.
  2. `jigsaw_valley_the_jade_tangle` (scene 376, v361, zone `33564780`, level 10348, depth 0): 313 actors, 85 bramble thickets, 31 monster activation tables (`MapEnemyCoverageTest` passes), no untracked report leaves. Needs re-import with route depth once placed in a mission route.
- **Refused (missing evidence):**
  - `442` (`punkin_king`): no `levels` row → no zone ID.
  - `349` (`emberlight`): 2 native default entrances (`Haven` vs `Next Floor (Subtown)`) — routing decision required.
  - `374` (`jigsaw_valley_perimeter_promenade_2`): extraction fails with `Empty config argument name`.
- **Deferred (each adds an untracked unsupported leaf):**
  - `281` (`concrete_jungle_totem_trouble_2`): 83× `ActionConfig$Compound` intersection hazards + 2× `Grim Totem` spawns.
  - `330` (`terminal_1` d23): 8× `ActionConfig$Compound` hazards + 4× `Dynamic/Elevator/Shadow Lair` elevators.
  - `328` (`terminal_core`): `ProjectXActionConfig$UnlockAchievement` area handler.
  - `361` (`aurora_isles_stone_grove`): `Dynamic/Lift Objects/Gold Key` scene spawn actor.

## Open decisions

1. **Heat Bubble (#12):** identify the exact actor config path or floor + enemy so homing can be verified instead of guessed.
2. **Haven sharding (#22):** keep `instances: 1` (single stable Haven) or shard via `instances: N` in `content/maps/town/haven/map.yml` (`worldId % N`, N× Haven tick/memory cost).
3. **Bulk Phase 9 diffs:** confirm whether large generated-content diffs per import batch are acceptable before scaling beyond cached scenes.

## Import traps

- `map-sources/` is untracked; stage shipped maps from `content/maps/<type>/<name>/native/scene.dat` plus a `map.yml` built from `native/metadata.properties`.
- `compileMapsFromSource` writes into `dist/content/` (or `-PdeploymentOutput=<dir>`) and compiles `scripts/compat/` against `TORTODRONE_DEPLOYMENT` (default `dist/tortodrone.jar`); use a disposable `-PdeploymentOutput` or delete regenerated `dist/content/maps/...` before running `prepareContent`.
- Never run `testAll` without explicit owner authorization.
