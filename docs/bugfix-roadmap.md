# Bug-report roadmap

Working plan for the owner's bug report of 2026-11-27. It records what is fixed, what
remains, the order the rest has to land in, and the traps already paid for. Update the
status column as work lands; do not restart the investigation from scratch.

Baseline: `main` at `3818f093` (0.44.3). Superseded: nothing.

## Status

| # | Reported bug | State |
|---|---|---|
| 1 | Scuttlebots attack to the right | Fixed, `3818f093` |
| 2 | Retrodes rarely move, charge spam | Fixed, `3818f093` |
| 6 | Dust Bunnies stationary | Fixed, `3818f093` |
| 7 | Health boxes always small hearts | Fixed, `3818f093` |
| 14 | Enemy aggro radius too small | Fixed, `3818f093` |
| 16 | WebUI blocks forced equipment | Fixed, `3818f093` |
| 3 | No speech bubbles on mission maps | Phase 3 mechanism (`13ae0a82`, `f62f4b0c`); refused: no bundled floor places a chat-bearing actor |
| 17 | Camera stuck after Razwog cutscene | Phase 3 (`9356dc1a`: content + runtime pinned; the view is unverified) |
| 8 | No spawn VFX | Phase 3 (`e5c16fe2`: spawned monsters are alive and in the creation activity; the stock particle model is refused) |
| 10 | Pre-placed coins not pickable | Phase 1 (claim path tested; no floor-level check) |
| 11 | ~99 % of enemies drop no loot | Fixed, Phase 1 (`45b93ded`) |
| 13 | Green treasure boxes inert | Fixed, Phase 1 (`cfe6b92b`) |
| 26 | Mineral crystals drop nothing | Refused, see Phase 1 notes |
| 15 | Recon modules not interactable | Fixed, Phase 2 (`01f6aa49`, `8252bca5`; opened on screen by `explore-interact 384`, after the prop-command crash in `SceneEntities` was fixed) |
| 21 | Snipes and Lab Slime Pet inert | Phase 2, refused in part: `Agent.behavior` has no data, Snipes needs a Haven source, the pet is in no bundled map |
| 9 | Spike wall re-seals, softlock | Phase 4, open with the trigger identified: entry 3317 (`Player Enter/Spawn Activate`) closes `door 1b` on entry, and the handler that re-opens it (3473) is refused — its native signal names are stripped (see Phase 4 notes) |
| 18 | Ironclaw rockets dead, boxes missing | Fixed, Phase 5 (`428d6a6c`, `eb3104af`): the trap's native UP action spawns the rocket `Bullet`; proven by `RocketBlockRocketsTest` and delivered to the stock client by `explore-rocket 320` |
| 19 | Stop Rockets button dead | Phase 4, in part (`bd6d2e7b`): the press reaches the rocket blocks and holds them down; the rockets themselves are #18 |
| 20 | Cog toggle walls dead | Phase 4, refused: the installed client keeps no link between the cog and the wall (see notes) |
| 24 | Wildwoods bushes indestructible | Fixed, Phase 4 (`1e2d6427`): `WildwoodsShrubTest` plus `explore-break 380`, which breaks a Gloaming Wildwoods Path shrub in the stock client |
| 25 | Wildwoods thorns, Snarbolax, no spawns | Fixed in part, Phase 7 (`f32a010f`, `9e52f496`): the thickets damage a knight inside their authored shape, the three floors place their authored monsters and the Lair spawns the Snarbolax (`WildwoodsThornsTest`, `WildwoodsSpawnTest`; not seen on screen). Refused: the Snarbolax's Rush `Bullet` part, the Lair's `Snarbolax Loot` compound table, one stripped activation (Phase 7 notes) |
| 4 | Thrown pots fly to the map bottom | Fixed, Phase 5 (`e5f60a53`; the client's own tile elevation, proven by `ThrownLiftFloorTest`) |
| 5 | Bomb Shell behaves like a statue | Fixed, Phase 5 (`d9ba48f6`, `14b1c9ee`, `eb3104af`): `BombShellLandTest` plus `explore-shell 337`, which throws the shell in the stock client and spawns its landing part at the knight's feet |
| 12 | Heat Bubbles jerky | Open decision 1: no such actor in the installed client or in `content/`; skipped, see Phase 5 notes |
| 22 | Haven always instance 10 | Fixed, Phase 6 (`74da26c4`; proven by `SceneInstanceIdTest` — the sharding policy itself is still Open decision 2) |
| 23 | Mission Lobby non-functional | Fixed, Phase 6 (`3ca254fb`, `6eb9e9d1`; console and stations proven by `MissionLobbyConsoleTest`, the floor advance by `MissionRouteSessionTest` / `MissionFloorSessionTest`; the vendor table keeps one seeded sample, not seen on screen) |

The list's original single cause — `SceneContentExport` exporting only
`HandlerConfig$Startup` and plain `StatefulProp` placeables, so the native handler chains for
loot, interaction, switches, traps, chat and behaviour never reached `content/` — is now
closed for the shapes that have evidence: Phases 0–9 bound `TableSpawn`, `Interaction`,
`Reference` stations, `Intersection`, `Shutdown` loot sizes, `ActorChat`, whole-family actor
rules, native `Bullet` actors and the button/trap state actions. What remains is refused
rather than unimplemented-by-oversight, and each refusal names the missing native config,
action class or evidence in its phase notes.

## Where the phases stand

| Phase | State |
|---|---|
| 0 deterministic imports | Done; two imports of a staged floor are byte-identical |
| 0b audits | Census done (449 scene ids still missing); box-rate and constant-divergence audits need the owner's citation decision |
| 1 loot | Done for monsters and treasure blocks; mineral deposits refused (#26) |
| 2 interaction | Done for prop interaction and recon modules; `Agent.behavior` refused (no data) |
| 3 presentation | Chat and cutscene camera carried end to end; spawn particle refused; visuals unverified |
| 4 map mechanics | Breakable blocks, One-Time buttons, Stop Rockets and the bush break landed on screen; cog walls refused; #9's trigger named |
| 5 items and projectiles | Lift elevation, Bomb Shell and the rocket `Bullet` landed, the shell and rocket seen in the client; Heat Bubble needs the owner's identification |
| 6 town and lobby | Instance ids allocate instead of pinning 10; Lobby stations and console serve the mission route |
| 7 Wildwoods | Thickets damage, floors spawn their monsters and the Lair spawns Snarbolax; three refusals |
| 8 legacy items | Five entries flagged reference-only, unlisted and ungrantable; invented Diskgun saw retired |
| 9 scene coverage | Two batches imported (327, 376); six further scenes refused or deferred with reasons |

Nothing in Phases 2–9 has been seen on screen, so every acceptance that needs the stock client
window is simulation-level only and is marked as such in its Status row and phase notes. The
reason recorded during those phases ("no working GLX") was wrong: the client renders on this host
once the inherited `LD_LIBRARY_PATH` is cleared, but the client also aborted at login on two wire
bugs (a place oid that aliased the `ServerObject`, and config objects streamed in name order), both
fixed on 2026-11-28. Only scene 337 has been walked since — `explore 337` passes; see
[Development](development.md#opening-the-real-client-for-a-graphical-check) for the launch
procedure.

## Content layering (applies to every phase)

Maps are placements. Behaviour is shared. Nothing gameplay-defining may be duplicated
per map, because the same monster, bush or box appears on many floors and the official
server keys drops off the actor config, never off the level.

- `content/maps/<type>/<name>/` — where things are: placements, portals, NPC bindings,
  per-scene tags and timers. No drop tables, no damage policy, no conversation text
  duplication.
- `content/monsters/catalog.json` — the global monster catalogue (already the source for
  waves and `/spawn`); a type gains `loot: small|medium|large` once, and every floor that
  spawns it inherits the drop behaviour.
- `content/loot/` — shared loot definitions: `monster.yml` (the three native sizes),
  `blocks.yml` (treasure boxes, mineral deposits), `pickups.yml` (crowns, heat embers).
  Weights come from the client's `Treasure/*` tables, not from a map.
- `content/_internal/provenance/actor-rules.properties` — shared per-config restores keyed
  by the exact client config name (the mechanism the bush fix uses). When a family
  behaves one way in the client, the rule covers every map that places it.

### Depth is a first-class input

Drops are not only species-dependent, they are depth-dependent: the client's tables use
`DepthListEntry` bands with bottom/top interpolation and a depth offset, and the value
ladders (`Treasure/Heat/Scaled Ember`, `Treasure/Crowns/Scaled Crown`, monster health
scales) change per band. Today the exporter pins every scene to depth 0 — its own import
report says "Prepared Scaled Ember for the scene export's depth-zero context" — which is
why a health box always resolves to the tutorial band and embers never scale.

So: a floor carries a depth (from its mission rank/floor, recorded in `map.yml` and the
map metadata), shared tables express bands, and the runtime resolves them at the scene's
depth. `HeartDrops.value(depth)` already takes a depth and is called with a hard-coded 0;
the same substitution is what makes loot match the official server across floors.

Rule of thumb: if a fix would need copying into a second map, it belongs in the shared
layer instead. Add a `validateContent` check that refuses a map which embeds a loot or
death-action graph, so the per-map shortcut cannot come back.

## Diagnosis checklist for "it works here, not there"

Most of this report is one of four causes. Check in this order before writing code.

1. **Shared rule missing.** Behaviour restored per client config name in
   `content/_internal/provenance/actor-rules.properties`. If the family has no rule, the
   actor is inert on every floor that places it.
2. **Scenes differ.** The two floors may place different native configs (a Haven shrub
   versus a Sky-Island shrub), or one map's export lost a handler the other kept. Compare
   the two maps' `native/import-report.txt`, not just the symptom.
3. **Depth.** Tables resolve per band; a depth-0 import can never show a ranked floor's
   drops.
4. **Runtime kind missing.** The action is exported but the engine has no kind for it
   (`TableSpawn`, `Bullet`, chat effects), so content lands and nothing happens.

### Worked example: the Wildwoods bushes

Crash Site's `Block/Breakable/Haven` breaks because of one line in the rules file:

```properties
# Original actor.xml: the Crash Site shrub blocks destroy their Source on damage.
actor.Block/Breakable/Haven.damage-action=destroy
```

`DamageSystem.blockHit` destroys a block only when its entry carries
`damage-action: destroy`; everything else falls through silently. The Wildwoods shrub is a
different native config (`Block/Breakable/Shrub - Sky Islands, Night`) with no rule, so the
field is absent and a hit does nothing. Nothing in the code is Crash-Site specific.

The stock client strips these block damage actions, exactly like the stripped
`SpawnRotatedActor.relative` behind the Scuttlebots, which is why the restore is by hand.
The durable fix is a family rule (`Block/Breakable/*`) or exporter derivation, never a
per-map data entry.

## Beyond the report (external audits, 2026-11-27)

The owner's 26 items are symptoms of a partial import, not the whole gap. Three external
sources were re-read: the local research archive notes, the KnightWire evidence bundle and
the installed client. Findings that the report does not cover:

| Gap | Consequence |
|---|---|
| 337 static scene ids (396 including Thetya XML) versus 18 bundled maps, 9 authored | Most dungeons do not exist; per-map bug fixes cannot cover the game |
| 327 known conversation edges missing (172 live `within` + 155 bundle-confirmed) | Stripped `ActionConfig` jumps: NPC dialogue dead-ends, matching the inert NPC reports |
| 70 confirmed + 32 contested constant divergences | Silent wrongness class (activity ids, flag bits, marshaller methods), never a crash |
| 204-row depth ladder, damage ladders, hitbox geometry | We pin depth 0, so damage scaling and drops are globally approximated |
| 243 approximation pools unvalidated against the preserved box-rate oracle, plus a six-spawn-table-name gap | Largest block of approximated content has a free independent check nobody has run |
| `unported-handlers.tsv`, `enemy-ai-refusals.tsv`, `stripped-census.tsv` | The refusal evidence that keeps us from inventing AI or handler behaviour |
| Shop stock and vendor rotation | Town services have thin live-derived fixtures; known stock gaps are catalogued |

Evidence bundle limits, so nobody over-claims it: its class index holds only 17
presents-level classes and no `projectx`/`tudey` message names, because payloads stay
opaque. It is usable for *values* and packet shapes we already model (a captured sale price
of 35,000 crowns / 500 energy for `Gear/Helm/Drake Scale Helm`, `GateSummary` configurations,
item and combat observations), never for "which messages did we never implement".

**Two blockers the first real graphical run exposed (2026-11-28).** Earlier acceptance was
recorded as "nothing seen on screen", so these had never been reached:

1. The entry town's place object id was `1`, the same id as the bootstrap `ServerObject`. The
   stock client keeps one object per oid, so its place fetch for Haven was answered from that
   cache with the `ServerObject` and the crowd place director died with
   `ClassCastException: ServerObject cannot be cast to PlaceObject` before the town loaded.
   Retail separates the two: the captured Haven session fetches the town place at oid 256 and
   the `ServerObject` at oid 33 (`local/sniffed/evidence/protocol/`), and records `instanceId`
   1 for the town. Template places now allocate from 7 upward (1..6 are the server,
   configuration, invocation, exchange, mission and love-test objects) and `instanceId` comes
   from the instance, not the place id.
2. Config-object arguments stream their fields in **declaration order**, not in name order. The
   scene exporter sorted each reflected field list by name for import determinism, which writes
   `TagConfig.derived` where the client reads `tags` and vice versa; the client's reader thread
   dies on `IllegalArgumentException: Can not set TagConfig field TagConfig.derived to
   [Ljava.lang.String;` and the session drops with `m.disconnected`. Any switch, help bubble or
   elevator whose config carries a `TagConfig` argument hits it. The exporter now keeps the
   reflected declaration order (`5a57d92a`) and six maps are re-imported with corrected
   `native/bindings.json`: `ancient_generator`, `jigsaw_valley_the_jade_tangle`, the three
   `shadow_wildwoods` floors and `terminal_1`, then `ironclaw_assembly`, `ironclaw_workshop`,
   `rescue_camp_state_2`, `crash_site` and `mission_lobby` (`ca2d35bb`). The five later maps
   also recover fields the old export dropped, which is the stronger half of the fix: the
   assembly had **no monster spawn actors at all** (27 `Character/Monster/Generic` single and
   wave spawn tag actors were missing), `ironclaw_workshop`'s switch buttons had lost
   `state.0/1.signal`, `state.1.tag` and `switch-mode`, `rescue_camp_state_2` had lost its
   `Dynamic/Gates/Control Panel (Mission)`, `crash_site`'s tutorial trigger props had lost
   `switch-states`, and `mission_lobby` reordered 234 embedded field arrays. Both imports of
   each of the first three are byte-identical under
   `scripts/check-map-import-determinism.sh`, and `validateContent` passes over 19 maps.

   Eight maps are still not re-imported, and none of them is blocked on zone identity: staging
   `map-sources/<name>/` from `native/metadata.properties` (`scene-id` → `id`, `kind` → `type`,
   `zone-id`/`zone-name`, `depth`) reproduces the zone a rebuild needs, proven on nine maps.
   Two Haven interiors additionally need the operator's own spawn coordinate, because their
   scenes carry 6–15 authored entrance markers and pick one by `spawn-x`/`spawn-y`
   (`Expected exactly one native default entrance, found 11`); `arcade` and `garrison` took the
   coordinate their shipped `map.yml` already names. What actually blocks them:

   - **Exporter refusals.** `bazaar` and `hall_of_heroes` stop at `Unsupported scene action
     com.threerings.projectx.shop.config.ShopActionConfig$OpenShop`, `haven` at
     `com.threerings.projectx.exchange.config.ExchangeActionConfig$OpenExchange`, and
     `advanced_training` at `Ambiguous native lift land action: Dynamic/Lift Objects/Heavy
     Statue`. These are the same station actions the roadmap already records as town-content
     kinds rather than scene actions; the Haven scenes author them as *scene* actions, so
     serving them is a client-visible feature (open shop/exchange for the activating pawn), not
     a mechanical re-import.
   - **The enrichment layer is not reproducible per map.** `laboratory`, `arcade`, `garrison`
     and `rescue_camp` export, but the raw single-map output drops what the shipped content
     carries: `actorDefaults`, `actorOrder`, `actorAliases`, `entranceAngles`,
     `portalAliases`, the per-actor `rotation`, `npcs`, and even authored actors (the
     Laboratory's seven hand-bound `Dynamic/Misc/Interact Node/Base` props, the Arcade's
     `town7` NPC, two authored garrison portals). All of that is produced by
     `ContentPresentation.compact`, which only runs from the whole-content
     `UnifiedExport.export` pass — the single-map `MapImport` path calls `exportMap` and skips
     it. Installing those four would delete authored content, so they are left as shipped. The
     mechanical next step is a compact pass callable for one map; measured, their embedded
     config arrays are already declaration-ordered or absent (the arrays they share with a fresh
     export show no reordering), so the client risk they carry is small.

   A re-import also silently reset the shared-mechanics opt-in: `ed0e0fd9`, `007b664a` and
   `ca2d35bb` installed the exporter's recomputed `shared: ["trap-cycles","statuses","combat"]`,
   dropping `"mechanics"` from nine maps that `254ab852` had opted in. That made
   `SharedMechanicsTest` fail and left those maps without the shared engine tables. Restored
   across all nine; the per-map import must preserve the shipped `shared` list, not take the
   exporter's.

**First real client-visible acceptance (2026-11-28).** With the place-id fix and the
re-imported bindings, `scripts/graphical-test.sh explore 337` passes against the unmodified
client on the owner's desktop display:

```
CHECK: native scene travel to 337
CHECK: scene 337 loaded at [0.5, 0.5]
PASS: native scene 337 loaded and the controlled knight moved freely (1.98 units, drift 0.00)
```

`explore-interact 337` loads the floor (349 actors, prediction drift 0.00) and now reaches the
authored prop interaction too: the router's hard ±320-cell box, which used to report `No
collision-walkable native route to Konway` for anything past 80 units, sizes its search from the
two endpoints instead. That floor's module at 126.5,137.5 sits across a monster-filled hall, so
the acceptance above is carried by `explore-interact 384`, whose module is 36.7 units from the
arrival point; `explore-break 380` covers the prop-damage side.

**Completability, proven on the client (2026-11-28).** `scripts/graphical-test.sh explore-exit
<scene-id>` walks the imported collision route from the arrival point into a native exit portal
and requires the server to move the client to the destination scene, so "can a player get out of
this map" is measured rather than argued. Every map that authors scene portals passes:

```
explore-exit 1     → portal 6514 → scene 445 (Garrison)
explore-exit 3     → portal 933  → scene 1   (Haven)
explore-exit 2     → portal 4538 → scene 1   (Haven, Bazaar)
explore-exit 445   → portal 3560 → scene 1   (Haven)
explore-exit 30893 → portal 945  → scene 445 (Garrison, the Laboratory)
explore-exit 318   → portal 2812 → scene 445 (Garrison, Hall of Heroes)
explore-exit 294   → portal 1526 → scene 1   (Haven, Advanced Training)
```

Clockworks floors author no scene portal — they advance through an elevator or gate — so for
those the same command covers loading and free movement only, and all of them pass:
`explore 398` (5.52 units), `320` (3.06), `324` (4.54), `351` (5.41), `218` (5.30) and earlier
`337` (1.98), all with prediction drift 0.00. Routing a floor's arrival to its elevator is the
next completability step and needs the elevator's own entry kind, not a portal.

`explore-exit 398` correctly refuses with `scene 398 exports no native exit portal`: the tutorial
floor ends through an authored sequence. The free-movement probe is skipped in exit mode,
because a cramped interior (the Arcade moves 0.46 units in that 4-direction probe) would
otherwise fail the gate before the walk starts; the walk itself is the movement evidence there.

Behaviour the engine lacks, found while working rather than reported: party loot payout
(native `TableSpawnPerMember`), native stats for wave and `/spawn` monsters (they spawn inert
with zero health), interaction handlers, the chat/effect layer, a bullet actor, tile
elevation, Haven's instance policy and the mission-lobby route. All but the instance *policy*
(Open decision 2, still the owner's) have landed by Phase 6.

The archive is reference material, not a data source to commit: record findings and
citations to its file names only, never its rows.

## Phase 0 — reproducible imports (done, `c58130e6`…`ed0e0fd9`)

Nothing later is reviewable until imports are deterministic. **Status: complete.**
`ancient_generator` and a staged `haven` both import byte-identically twice; see
`scripts/check-map-import-determinism.sh` and the notes below.

Measured defect: importing one unchanged scene twice gives different output.

```
item_consumable_crowns_copper_crown_2128_table_0_0
item_consumable_crowns_copper_silver_crown_2128_table_0_0
item_consumable_heat_ember_2_2133_table_0_0   pickup-heat: 5
item_consumable_heat_ember_1_2133_table_0_0   pickup-heat: 1
```

Same `scene.dat`, same exporter. The stock client resolves a random spawn-table entry
for a *placement* and names the entry after the pick, so the export bakes one random
variant and rewrites `actors.yml`, `native/bindings.json` and the pinned
`sha256.bindings.json` on every run.

Steps:

1. [x] Stop sampling placement tables at export time. A `DungeonActionConfig$TableSpawn`
   placement now becomes a scene-startup trigger carrying the table, so the scene rolls it
   at start exactly as the native placement did (`c58130e6`). A table the engine cannot
   express yet keeps one sampled representative from a fixed seed, and the sample is named
   in `native/import-report.txt` with its seed and the reason. Scope was
   `collectStartup`, not `sceneTableAction`/`sceneTableEntry`/`singleSceneTableActor`: those
   already emulated tables as typed runtime graphs.
2. [x] Determinism check, `scripts/check-map-import-determinism.sh [map] [game-dir]`,
   committed with this entry. It imports one staged map twice and
   requires byte-identical output, then removes the regenerated deployment map so a later
   `prepareContent` is not refused.
3. [x] Drift recorded and reconciled for the staged map; see "Phase 0 notes".

Acceptance: two consecutive `compileMapsFromSource` runs produce no diff; `validateContent`
and the map tests pass. Met for `ancient_generator` (and verified once on `haven`).

### Phase 0 notes

- Two independent defects, not one. Beyond the baked table sample, two *unspecified orders*
  also rewrote the map on every run: `Yaml.write` dumps a map in iteration order while
  `Map.of` randomises it per JVM (`6a79c2c7`, `UnifiedExport`), and
  `Class.getDeclaredFields()`/`FireCatalog.DataValue(Map)` field order did the same inside
  `native/bindings.json` (`d54b49d4`, `FireCatalogExport` + `FireCatalog`). All three are
  fixed; each alone left the map still rewriting itself.
- The baked sample was `Treasure/Crowns/Scaled Crown` resolving *items*, which the engine
  cannot roll: those placements keep a seeded representative. Fifteen heat embers in scene
  337 resolved a `RandomEntry` root and are now true runtime rolls with the native 100/10/1
  weights. This is the Phase 1 `TableSpawn` gap showing through, not a Phase 0 workaround:
  `content/loot/` plus an item-table kind is what removes the remaining samples.
- A fresh import still writes a per-map `mechanics.yml` restating shared data: 1405 `gear.*`
  rows keyed by native config path, 1033 `status.*` rows, plus `player.collision-flags` and
  `actor-templates`. `UnifiedExport.exportMap` compares those keys against
  `shared/combat.yml` (readable item ids) and `shared/statuses.yml` (empty on purpose,
  values come from `_internal/statuses.json`), so every shared value looks map-local. The
  re-import reconciled by not committing the file, following `254ab852`, which deleted ten
  such copies. Durable fix, for the loot phase: compare in one namespace (translate the
  shared gear table to native configs, or seed the status map from `_internal/statuses.json`)
  and refuse a map `mechanics.yml` that restates a shared value.
- The refreshed `content/_internal/default-source.properties` also published
  `_internal/provenance/legacy-items.txt`, which `9f362702` added without refreshing the
  manifest. Unrelated to determinism; recorded here so it is not mistaken for drift.
- Verification boundary. `validateContent`, `build`, `ContentManagerTest`,
  `MapEnemyCoverageTest`, `SceneSimulationTest` and `LazyMapLoadTest` pass with the
  re-imported scene, and the two import runs prove determinism. **No graphical run completed at
  this point**: `scripts/graphical-test.sh explore 337` was started twice and interrupted (the
  "no GLX" reading of those attempts was wrong — an inherited `LD_LIBRARY_PATH` broke the client's
  GL loading, see [Development](development.md#opening-the-real-client-for-a-graphical-check)),
  so the
  one runtime path this phase introduces — scene start rolls an ember table and spawns a
  pickup — is confirmed only by load-time graph validation and scene simulation, not on
  screen. Fifteen embers is also the only native table shape that reaches a runtime roll;
  the pre-existing 94 startup triggers in this scene carry choice effects, not spawns, so
  this combination is new and deserves the first look in the next graphical pass.
- `scripts/compat/` is not compiled by any Gradle task, so the exporter changes are proven
  only by the two import runs above. Run
  `java --class-path dist/tortodrone.jar scripts/build/StockTools.java probes-compile` before
  trusting any probe report.

## Phase 0b — cheap external audits (before Phase 1)

Independent checks that can expose existing defects without importing anything. All three
were re-read on 2026-11-27 from the local archive notes and the evidence bundle; they found
the Gap table above, not new code defects yet. One commit
per audit, findings recorded in this file; no behaviour change in the same commit.

1. **Box-rate oracle.** Join our 243 approximation pools against the preserved
   `box-drop-rates.tsv` oracle (244 of 244 spawn-table names match exactly), report every
   pool whose compiled expectation disagrees, and resolve the six spawn-table names the
   archive flags as missing. Acceptance: a committed mismatch report, each item triaged.
   *Not started.* The committed form needs one decision: the oracle is cited by file name
   only, so a "committed mismatch report" can carry our pool ids, our compiled expectation
   and the size of the disagreement, but not the oracle's own rate rows.
2. **Constant-divergence audit.** Walk the 70 confirmed (and 32 contested) finds against our
   activity ids, flag bits, marshaller methods and service constants. Every hit is either
   fixed or recorded as an accepted divergence with a reason. This is the class of bug that
   never throws. *Not started*; same citation constraint as the box-rate audit.
3. **Scene census — done.** `scripts/content/scene-census.py <scenes.jsonl>` joins the
   preserved inventory to `content/maps/*/*/map.yml` and prints the missing/extra split;
   `--check` fails when a bundled map is not in the inventory, i.e. when the inventory is
   older than the map set. Imported nothing, changed no behaviour.

   Measured against the inventory on 2026-11-27:

   | | |
   |---|---|
   | Inventory | 2003 captured scenes, **468 distinct scene ids**, up to 26 versions of one id |
   | Bundled | 17 maps, all 17 present in the inventory (no extras) |
   | Missing | **451 scene ids**, all of them unrenderable today |

   | Class | Missing ids |
   |---|---:|
   | `LevelSceneConfig` | 392 |
   | `GuildHallSceneConfig` (+1 alternate spelling) | 44 |
   | `TownSceneConfig` | 5 |
   | `TrainingSceneConfig` | 5 |
   | `DesignSceneConfig` | 3 |
   | `MissionSceneConfig` | 1 |
   | `WorldSceneConfig` | 1 |

   This corrects the Gap table's "337 static scene ids (396 including Thetya XML)": the
   captured inventory alone carries 468 ids across 2003 scene versions, so Phase 9's batch
   plan is sized at 392 combat floors plus 44 guild halls (a subsystem that is not served),
   not 337 scenes. Version counts also mean a batch must pin the version it imported; the
   inventory keeps up to 26 captures of one id, and `native/metadata.properties` records only
   the one that was used.

## Phase 1 — loot (done except item #26, `cfe6b92b`…`66d0fc11`)

Runtime and export both, or loot stays invisible to the engine.

1. [x] Runtime: `TableSpawn` / `TableSpawnPerMember` as a fire-graph kind, resolving entries
   from a named shared table. Per-member awards need a real transaction —
   `SceneSpawns.pickup` refuses party item claims outside a solo instance because a claim
   has one claimant today. Do not weaken that invariant; add the per-member path.
2. [x] Export: the monster's native `HandlerConfig$Shutdown` resolves to a loot *size*, and
   the catalogue stores `loot: small|medium|large`; the graph itself lives in
   `content/loot/monster.yml`. Treasure blocks and mineral nodes reference
   `content/loot/blocks.yml` the same way. Crowns and embers stay `pickup-item` rules in
   `actor-rules.properties`. A map therefore gains drops without inheriting a table, and a
   new floor that places the same bush or monster works with no import change at all.
3. [x] Depth: stop collapsing bands. Record each floor's depth in `map.yml`/metadata, export
   depth-listed tables as bands rather than the depth-zero pick, and pass the scene depth
   into loot and health resolution.
4. [x] Content: re-import `ancient_generator` first (pinned opening floor, smallest risk),
   then `ironclaw_assembly`, then the Wildwoods floors.
5. [x] Rates come from the client config (`Treasure/Monster/*`, `Treasure/Block/Treasure,
   Normal`, `Treasure/Mineral/*`). The KnightWire bundle has no loot odds and no Pickup
   records, so it cannot confirm rates.

Acceptance: a deterministic unit test per table shape, then one floor where monsters,
a green box and a mineral node all pay out. Met for the monsters and the green box on scene
337; the mineral node is refused with its native evidence and stays open as item #26.

### Phase 1 notes

**What pays, and how it is proven.** `LootTableTest` wires one deterministic case per node
shape (weighted, equal, sequence, optional, first, depth, table, crowns, heat, refused) from hand
built nodes, then breaks six green boxes on a bundled floor with a member present and counts the
pickups the break adds, so placed pickups and the acceptance both hold. `MonsterLootSizeTest`
kills a sized monster on bare terrain that carries no placement and no table, and shows a type
the client authors no size for paying nothing. Party awards pay one claim per active member
instead of refusing a party item claim.

**Refused: the mineral node pays nothing (item #26).** Not a missing table name — a missing
shape and a missing actor path, both read from the installed client:

- `Block/Mineral/<Mineral> Node` is a `ConfigReference` derived from
  `Block/Mineral/Parts/Mineral (Base)`: `DungeonActorConfig$StoneBlock`, `hits`/`block-hits` 3,
  `damageMask` 3, `damageAction` **null**, and its only payout is `handlers[0]`
  `HandlerConfig$Shutdown` → `DungeonActionConfig$TableSpawn` (`location` = `TargetConfig$Source`,
  `relative` true) whose table is the `Spawn Table` parameter. `SceneContentExport` refuses a
  block that carries handlers, and the engine's `StoneBlock` kind destroys on the last hit
  without running a shutdown graph, so nothing can pay today.
- The parameter resolves per mineral to the spawn table `Treasure/Mineral/<Mineral> Deposit`
  (crimsonite, valestone, moonstone, luminite, dark matter): an `ItemRarityListEntry` over
  `Mineral/Dungeon/<Mineral> Deposit 1`…`4` (rarities 1–4) with `depthWeight` =
  `ItemDepthWeightConfig` **`Mineral Deposit`**: rarity 1 `weight` 200, rarity 2 100, rarity 3
  `idealDepth` 5 / 50, rarity 4 `idealDepth` 9 / 10, plus a rarity-5 rung `idealDepth` 12 / 2
  with no item. `DepthWeight.et(depth)` interpolates linearly from 1 to `weight` between
  `startDepth` and `idealDepth` and holds `weight` above it, so the weights are a function of the
  floor depth. No loot node shape expresses that: a `depth` node selects a *child* per band and
  the value ladders interpolate *bounds*, never weights. Pre-computing one weighted band per
  integer depth (0–12 plus a final band) would restate one shared ladder five times, so it is
  recorded as refused instead of authored by hand.
- The awarded item is `ItemConfig$MetaMineral extends ItemConfig.Gear`, whose `h(slot)` is true
  only for slot 5 and whose carrying/deposit action is `DungeonActionConfig$EquipMetaMineral`.
  `WorldProfile.Slot` has no mineral slot, so the generic claim would grant a persistent
  `MetaMineral` directly to the arsenal — different behaviour from the native carry. This is the
  "Actionable mineral actor" the earlier refusal comment named.

Both halves must land before #26 can move: an item-rarity node shape fed by
`content/loot/weights.yml`, and a mineral carry slot plus its deposit action.

**Floors re-imported** with depth recorded: `ancient_generator` 1, `ironclaw_assembly` 15,
`shadow_wildwoods_path` 5, `shadow_wildwoods_ruins` 6, `shadow_wildwoods_snarbolax` 7. The
remaining twelve maps keep no depth, so their tables resolve at the depth-zero band; towns,
training and the lobby have no dungeon depth to record. Re-imports stay byte-identical
(`scripts/check-map-import-determinism.sh ancient_generator` passes after the export changes).

**Item #10 (pre-placed coins) is not proven fixed.** The claim path is unchanged and
`ScenePickupClaimsTest` owns it, but nothing here shows a bundled floor's placed coin being
claimed end to end, and the Phase 0 re-import changed only which table spawns the embers.

## Phase 2 — interaction and NPCs (`01f6aa49`, `8252bca5`; recon module opened on screen)

1. [x] Bind `PlaceableConfig$Prop/StatefulProp` carrying `ProjectXHandlerConfig$Interaction`
   and map `StartConversation`, `CreateItem`, `SetObjective`. Same work unlocks recon
   modules and the Mission Lobby stations. **Done for StartConversation and SetObjective;**
   `CreateItem` stays refused (see the notes).
2. [ ] Export `ActorConfig$Agent.behavior`; allow `Agent`-kind actors to wander, follow and be
   talked to (Snipes, Lab Slime Pet). **Refused: the installed client carries no behavior
   data at all.** "Be talked to" needs no new code — a placed NPC is already interactive
   when a dialogue is authored for its config — but the two named actors cannot be finished
   this phase (see the notes).

Acceptance: interact with a recon module and with the Lab pet in one isolated graphical
run. **Half met on screen**: `explore-interact 384` opens the Snarbolax arena's `Codex
Snarbolax` module in the stock client (see the notes). The Lab pet half stays refused — it is
in no bundled map.

### Phase 2 notes

**What landed.** A native `ProjectXHandlerConfig$Interaction` is now bound instead of being
reported as an unsupported handler. Where the placeable owns an actor the prompt rides on
that actor, exactly as it already did for town stations and authored NPCs; where it does not
(the recon modules are `PlaceableConfig$Prop`), the placeable entry becomes a
`SceneInteraction` prepared entry: the native entry key is the client's interaction target
(`EntityKey$Entry`), the region is the placeable's own shape inflated by the handler's
`DefaultShape.expansion`, and pressing interact runs the mapped graph on the next scene tick
with the entry as source and the knight as activator. `SceneActions` already had
`conversation` and `knight-objective`, so `StartConversation` (through an authored
`@conversation/` dialogue, the path the tutorial NPCs use) and `SetObjective` reuse verified
kinds rather than a new one.

**Imported.** `ancient_generator` entry 3977 (`Dynamic/Recon Module/Monstrous Codex`,
`Recon Module/Monstrous Codex/Codex Battlepod`) and `shadow_wildwoods_snarbolax` entry 1849
(`Codex Snarbolax`); its entry 1829 is a help-bubble *actor*, so it keeps the actor path and
reports nothing. Both Codex graphs are a single `part 1a` node whose response is
`ClearDialog` at the Activator, so the authored dialogues close and hold no invented jump.
Entry 4923 (Ironclaw) and 4947 (Wildwoods path) are Arsenal Zones, which are StatefulProps
with an actor and an empty `Compound` action: they stay on the actor path, unchanged.
Two consecutive imports of `ancient_generator` are byte-identical (two fresh
`-PdeploymentOutput` trees, `diff -r`).

**Refused: `ActorConfig$Agent.behavior` (item #21, wander/follow).** The field is real
(`@c(oc=true) ConfigReference<BehaviorConfig>`, alongside `turnRate`), but the installed
client ships **no behavior data**: the `behavior` config group exists and holds **0**
configs, all 54 Agent-kind configs resolve with `behavior = null` (Snipes, the Haven/Garrison
snipes, the `Walk`/`Fly`/`Sit` variants, every Stranger), and the archive's own config dump
independently lists `behavior` as 0 rows. The KnightWire bundle cannot help either: its
`NPC` category is empty. Wander/follow parameters would therefore be invented, so both
`SceneWander` and `SceneFollow` stay reachable only from the authored `actor-rules.properties`
restores that already existed. A snipe that "just stands there" is what the shipped config
actually says.

**Refused: Snipes needs a Haven re-import that would regress the map.** Snipes
(`Character/NPC/Haven/Stranger/Snipes`) is a spawned `Stranger` whose actor config carries the
Interaction handler (`StartConversation Haven/Strangers/Snipes`), and its conversation is two
nodes (`m.hav_snipes_1a`, `m.hav_snipes_2a`, speaker key `n.hav_snipes`). Authoring that
dialogue is enough for the existing runtime to make it talkable — no code change. It was
authored, exercised and then withdrawn: `map-sources/haven/` is a stale preview (its
`map.yml` has `spawn-x/-y` and no `defaultSpawn`/`instances`/`zone`, and a fresh import writes
an `actors.yml`, `portals.yml` and `map.yml` that differ from the shipped Haven and drops the
eight authored `npcs/*.yml`). Re-importing would silently rewrite the town. Stage Haven from
`content/maps/town/haven/native/scene.dat` plus a `map.yml` carrying the shipped
`defaultSpawn`/`instances`/`zone` before authoring `dialogue.snipes`.

**Refused: the Lab Slime Pet is not in any bundled map.** No bundled scene places it: the
Laboratory's only slime is the `Companion Cube` wave spawn, its NPCs are the eight
`Prop/Knights/Static NPC (Conversation)` props (Biotech, Biscotti, Geo Knight, Lab Progress)
and the alchemy/harness station actors, and no actor config named after a "slime pet" exists.
Owner input is needed: which scene, and the creature's display name. The Laboratory's own
static-NPC props are the natural next target — each is already a placeable Interaction with a
`StartConversation`, so authoring those dialogues (and re-importing from a staged Laboratory)
is the same work as the recon module.

**Refused: `CreateItem` (and the station-style interaction actions).** The phase names
`CreateItem`; the engine has no kind that grants an item from a scene graph (drops arrive
through the per-member claim path Phase 1 built). `OpenCrafter`/`OpenExchange`/
`OpenHarnessInstaller` interaction actions are town-content station kinds, not scene actions,
and `Conditional`/`SpawnActor`/`FireEffect` interaction graphs are reported by class name.
Everything unmapped is reported in `native/import-report.txt` with its native class, never
approximated.

**Acceptance met on screen (`explore-interact 384`).** `scripts/graphical-test.sh
explore-interact <scene-id>` drives free movement, routes the knight to the scene's exported
`SceneInteraction` entry, waits for the stock prompt (`Knight._actionEntity` =
`EntityKey$Entry`), presses interact and requires the native `ConversationDialogInfo`. On the
Snarbolax arena (384, the `Codex Snarbolax` module at 19.5,18.0, 36.7 units from the arrival
point) the run reports `CHECK: stock client shows the native interaction prompt for entry 1849`
and then `PASS: ... prompted the stock client and opened conversation
m.monster_codex_snarbolax`, with `explore-384-interaction-prompt.png` and
`explore-384-interaction-dialog.png` captured. Two harness faults had hidden this, and the third
cause was a server defect:

1. The router stopped at a hard ±320-cell (±80 unit) box, so a prop past that distance looked
   unreachable (`No collision-walkable native route to Konway`). One shared search now sizes its
   box from both endpoints and retries one margin wider.
2. A native arrival can leave the pawn a fraction outside the walkable floor; a search started
   there expands nowhere. The search now snaps onto the nearest walkable cell, and the walk logs
   its route length, its waypoint progress and a fifteen-second stall with the position.
3. **The interaction itself disconnected the client.** `SceneEntities.controllerCommand(String)`
   mapped every matching interaction point through the authored command and then called
   `findFirst()`, so a prop that carries only a graph (every imported recon module) mapped a null
   and `Optional.of(null)` threw out of the scene delivery loop, which closed the socket. The
   lookup is a plain loop that can answer null; `SceneInteractionTest` now pins both the
   no-command and the forced-command answer.

The scene 337 (`Ancient Generator`) module at 126.5,137.5 is reachable by the fixed router but
its walk crosses the floor's monsters, so 384 is the scenario that carries this acceptance.

## Phase 3 — presentation

1. [x] `ActorChat` effect end to end: exporter → `SceneEffect` → `SceneActorWire` → client.
   The mechanism is complete and pinned; no bundled floor authors a chat yet (see notes).
2. [x] Camera: `switch-states`/`startup-state` are exported and the native
   `config.argument.Set Tag` resolves, so a stateful cutscene camera returns to the knight.
   Pinned on the Ancient Generator floor; the client-side view is still unverified — that floor
   now loads and moves in the stock client (`explore 337`), but no cutscene camera return has been
   watched.
3. [x] Spawn VFX: native monster stats (health, speed, targeted speed, activate-time, timing,
   defense) are in `content/monsters/catalog.json`, so a wave or `/spawn` monster is no longer
   inert and starts in the native spawning activity 3 on every creation path. The stock
   `particle/fx_spawn_monster` model is refused (see notes): it is a `ModelConfig`, and no
   effect config in the installed client resolves to it.

Acceptance: a mission floor shows a speech bubble, the camera returns after the dialogue,
and a spawned monster plays its creation animation. **Partly met**: the camera returns and a
spawned monster is alive and in its creation activity, both pinned by tests; no bundled floor
authors a speech bubble, and nothing here has been watched on screen.

### Phase 3 notes

**What landed: the bubble itself.** `DungeonActionConfig$ActorChat` is the only speech-bubble
mechanism the client has, and it renders only when the effect config resolves to
`DungeonEffectConfig$ActorChat` — of the 69 shipped effect configs exactly one does,
`Feedback/Actor Chat`. So the exporter maps the action to an `actor-chat` node carrying the
message bundle, balloon style, speaker key and target (`Source` in every shipped instance,
`Activator` and `Tagged` supported with the same refusal discipline), `SceneActions` resolves
the speakers, `SceneEffect` carries the four client fields and `SceneActorWire` streams a
`com.threerings.projectx.dungeon.data.effect.ActorChatEffect` with the base effect fields
followed by `_bundle`, `_speaker`, `_message` and the
`ProjectXActorSpriteConfig$BalloonStyle` ordinal (`HELP, TALK, SHOUT, EMOTE, THINK`; the
client runs with `com.threerings.io.enumPolicy=ORDINAL`).

**Refused: no bundled floor can show a bubble today.** Exactly three stock actor configs
author an `ActorChat`, and none of them is placed by a bundled map: `Character/NPC/Winterfest/
Impostoclaus, Dungeon` (8 `SHOUT` lines), `Character/NPC/Missions/Rank/09/9.1/Arkus/Arkus,
End` (`m.silent_legion_3a`) and `Character/NPC/Missions/Tutorial/Final Test/Mini Boss/
Scorcher, End` (`m.razwog_defeated`). All three keep the handler on the *actor* config, not
on a placeable, so the exporter binds an actor-owned `ProjectXHandlerConfig$Interaction` (with
no conversation behind it) as `interaction-graph` on the actor entry, and
`SceneEntities.interactActor` runs it with the actor as source when a knight presses interact
(`ScenePublisher` reaches it after the station and conversation bindings decline). A
`compileMapsFromSource --replace` re-import of `ancient_generator` is byte-identical because
no actor on it carries such a handler. An entity-counting check is not the acceptance here: a
bubble on a mission screen needs a floor that places one of those three actors.

**The camera was already exported; what was missing was a mission-floor proof.**
`Environment/Stateful Camera` is a `DumbSwitch` actor (2 states) placed through the
`Camera/Toggle Camera, Global` stateful prop. `switch-states` and `startup-state` travel in
`actors.yml` (the option-to-state mapping is authored per config option in
`_internal/provenance/actor-rules.properties`), and the `Set Tag` *parameter* resolves through
`sceneTags` (`implementation.tags.tags[0]`), which is why the cutscene script's tagged
`next` signals have a target at all. `CutsceneCameraReturnTest` pins the six Ancient Generator
cameras: five start Off (state 1, START cleared, `stateEntered` = creation tick), one is
authored On, every `cam_*` tag is exported, and the authored `next` returns a camera to the
free state with START re-armed (and a further `next` re-locks it, `DumbSwitchLogic` wrap).
`StatefulCameraSessionTest` already covered the Crash Site cameras through a live session. The
bounded-camera *rendering* (`world/environment/bounded_camera.dat`, Extent 100000 versus 0.01)
is unverified: this environment cannot open a GL window.

**Spawn VFX: the catalogue gap was the bug.** The catalogue exported only a monster's attacks,
and a wave or `/spawn` monster takes its whole spec from there, so it arrived with `health 0`
and `speed 0`. It now reuses the placement exporter's stat block: `health` (with the
`health-scale` that produced it, or the fixed pool five configs author), `speed`,
`targeted-speed`, `activate-time`, `react-time`, `death-time`, `min-react-percent`,
`turn-rate`, `show-health` and `defense.*`. Scales resolve exactly as a placement resolves
them (depth 0, MEDIUM), so a GM spawn and a placed monster of the same config agree.
`MonsterSpawnStatsTest` pins all 222 exported types plus both creation paths: `activity == 3`
at creation, health and speed non-zero, identical pools. Activity 3 needs no new code: the one
`SceneEntities.spawn` line sets it whenever `activate-time > 0`, and waves and GM spawns now
carry that field. 22 types natively author `activate-time 0` (they spawn through a script), so
they correctly keep the ordinary activity.

**Refused: `particle/fx_spawn_monster` is not a server effect.** The path exists in the
installed client as `rsrc/particle/fx_spawn_monster.dat`, a `ModelConfig`. No
`EffectConfig` in the shipped config set resolves to that model, so emitting an effect for it
would mean inventing a config name and a wire payload. The creation animation the owner sees is
the client's render of the spawning activity, which is what the server can actually assert.

## Phase 4 — map mechanics (`1e2d6427`, `bd6d2e7b`; the bush break now seen on screen)

1. [x] Switch export: `switch-mode`, `switch-states`, `state.N.tag/signal`. The One-Time
   button family is restored and the Stop Rockets button now reaches its rocket blocks
   (`bd6d2e7b`). The cog toggle walls are **refused**: the installed client keeps no link
   between the cog and the wall (see notes).
2. [ ] Trap export: sensors and `state.N.action`. The sensors and the hazard cadence are
   already exported; the `state=UP` action that fires the rocket is client data the engine
   cannot spawn yet, because the rocket is a native `Bullet` actor (see notes). Pad
   regeneration for respawnable boxes is untouched.
3. [x] Block export: `damage-action` → breakable bushes. Restored as a whole-family rule
   (`Block/Breakable/*`) and re-imported for the Wildwoods path and ruins. Damaging thorns
   are refused: the installed client ships no thorn config.
4. [ ] Spike seal: **not started.** The per-source once latch (or `IntersectionStop` →
   `signal-stop`) is still the plan; nothing here changes `SceneTick`'s `remaining`
   predicate, which stays load-bearing for `SceneActionsTest`.

Acceptance: Ancient Generator's gate stays open after the wave is cleared; Ironclaw's
walls, rockets and button work; a Wildwoods bush breaks. **Two of three met**: the bush breaks
in the stock client (`explore-break 380` — the probe walks to the nearest `Block/Breakable`
actor, swings with the stock controller and requires it to leave the client's world, with
before/after captures; `WildwoodsShrubTest` pins the same hit headlessly and the unbreakable
sky-island block staying), and the Stop Rockets button stops its rocket blocks
(`RocketBlockButtonTest`). The rockets themselves now reach the client too: `explore-rocket 320`
waits beside the assembly floor's nearest rocket block, lets the block's own authored cycle raise
it, and requires the trap's native `Bullet/Dynamic Objects/Rocket Block/Rocket Block Rocket` in
the stock client's subscribed world (it arrived at the launch point, 25 units from the arrival
point — the walk to that block crosses closed factory doors, so the scenario witnesses delivery
rather than an in-frame rocket). The gate (#9) and the walls (#20) stay open, #9 now with its
trigger named.

### Phase 4 notes

**What landed: the bushes and the Stop Rockets button.** `1e2d6427` makes the actor rules
accept a whole-family key (`actor.<prefix>*.field`), so one shared line restores every
`Block/Breakable` member instead of a line per config: the client strips the destroy-only
`damageAction` there (damageMask 3, blockDamage true, damageAction null) and keeps only
actions with a visible effect, such as the Beast Dens hive's destroyed-variant spawn, which
is why a family value never replaces a field the client still exports. `WildwoodsShrubTest`
proves the shrub dies on one hit while an unbreakable sky-island block on the same floor
survives.

`bd6d2e7b` restores the rest of the `Dynamic/Switch/Button` One-Time family
(`One-Time (Multi)`, `Rocket Block Control/One-Time`, `Rocket Block Control/One-Time
(Multi)`): each keeps one `IntersectionStart` handler and a stripped state-1 Signal whose
name and tag are the `(On Signal)`/`(On Tag)` parameters, exactly the shape of the
already-restored `Button/One-Time`, and the exporter now pins that footprint. Ironclaw
assembly is re-imported: five buttons gain `switch-mode: button-once` plus
`state.1.signal/tag`; the only other drift is two `interaction-action: Interact` lines from
the Phase 2 binding. The Stop Rockets pair is `DOWN -> rocketblock 1a`, whose ten traps
authored `QUICK` cycles. `RocketBlockButtonTest` shows them up on the QUICK cycle, presses
the button with a knight standing on it, and requires the same phase of the cycle to hold
`DOWN` for 30 s.

**Refused: the rockets themselves (#18).** Nothing is missing from the client side. The
rocket block is a `DungeonActorConfig$Trap` whose single handler is `state = UP` →
`Conditional(Tagged("")) { SpawnActor(Bullet/Dynamic Objects/Rocket Block/Rocket Block
Rocket, Type=Fire) } else { same, Type=Normal }`; the empty Tagged guard resolves no actor
and the placement authors `Fire Probability 0.0`, so the else branch is what runs, and the
rocket is a `DungeonActorConfig$Bullet` (fuse 8000, speed 3.5, `startMoving`, collisionFlags
1024, detonation `DamageRegionFromPoint` with the Hazard/Hazard Base scales). The engine has
no actor kind for it: `Bullet` is a `Mobile` on the wire (`_origin`, `_z`, `_clientOid`,
`_controlDelta`, `_faction` plus the Mobile fields), so both the add and the delta layout in
`SceneActorWire` would need declaring and verifying, and `SceneEntities.SUPPORTED` has no
moving non-monster kind (`Bomb` is a static hazard patch). Until that lands, the trap keeps
its sensor and hazard action and fires nothing.

**Refused: the cog toggle walls (#20).** Two separate actors, and the client keeps neither
half of the link. `Dynamic/Misc/Toggle Walls/Toggle` is a `DungeonActorConfig$Switch` with
two states whose `stateActions` are both stripped `SpawnActor(null)` no-ops, whose parameter
list is empty (no `Tag`, so no signal can address it) and whose only handler is a damage
handler that plays `Hit Flash/Object Hit`. The wall is `Dynamic/Misc/Toggle Walls/Parts/Wall
Base`, a `Door` (`open` true, doorSpeed 10, four sprite states extend/state-on/retract/
state-off) whose two `SignalStart` handlers had their names stripped and whose placeables
carry no arguments and no tags. Nothing in the installed client says which signal opens or
closes a wall, and the KnightWire bundle records no such observation, so restoring it would
be invented data. What the client does say is exported already: `start-open` from `open`, so
a wall that starts open stays walkable.

**Open: the spike seal (#9). The trigger is now identified.** The Ancient Generator's own
export says exactly which footprint seals the arena: entry **3317**, config
`Player Enter/Spawn Activate`, a polygon at about (-0.5, 64.5) whose authored action is
`sequence[signal activate "spawn 1b", signal close "door 1b"]`. `door 1b` is the
`Door/Iron Gate/Monster 3` at (0.5, 74.5) that starts open, so stepping into the arena is what
closes the gate behind the party — the reported re-seal, authored, not invented.

Two halves decide whether it can land, and only one of them has evidence:

1. **The closing half exists and is not imported.** The imported `actors.yml` keeps entry 3317
   only as an area sensor (`event: signal-start`, `signal: intersection`, `watch-tag:
   area:3317:0`) with no action, so the served floor never closes that gate at all: a party can
   walk back out today. `SceneActions` already has `signal`, so attaching the authored action is
   importer work, not new gameplay.
2. **The re-opening half is refused.** The signals that would release the party again are
   `activate outro_start-doors` / `outro_cutscene0` / `outro_start-lockwarp` reaching the
   handlers at 3473, and the import report records those two handlers as refused — "Native
   signal name is stripped or empty". Nothing in the installed client names their signal, so
   which one opens `door 1b` cannot be read from the data.

Landing (1) alone would replace today's permissive floor with a guaranteed softlock, so #9
stays open until (2) has evidence. The once-per-source latch the plan describes is still the
right shape for (1) — a footprint that fires on every entry would re-close a gate an admin
deliberately re-opened — but it cannot be verified without (2).
`SceneTick`'s retained-actor `remaining` predicate stays untouched.

**The Wildwoods thorns (#25): corrected in Phase 7, not refused.** This phase searched the
*actor* group (`--list thorn` and `--list bramble` are empty over actors) and concluded the
client authors no thorn. That was the wrong group: the thickets are *placeables*
(`Dynamic/Hazards/Bramble thicket/Bramble 1x1, 01`, `... 02`, `Bramble 3x3, 01`), and Phase 7
now imports and applies their native intersection damage. This paragraph is kept as the
record of the wrong search, not as a blocked item.

**Not re-imported: `ironclaw_workshop`.** Its map source was staged from
`content/maps/level/ironclaw_workshop/native/scene.dat` (sha256 matches the shipped
metadata) and imports cleanly, but the fresh import samples different mineral-node tables
(`valestone`/`luminite` placements become `dark matter`) than the shipped map, and two fresh
imports agree with each other, so the shipped map predates the current sampler. Its four
One-Time buttons therefore stay inert until that drift is reconciled; the assembly floor
carries the acceptance.

**One refusal the assembly import needed: `UseEnergy`.** The Bodyguard devices run a
`ProjectXActionConfig$UseEnergy` (amount 0) around a spawn of an actor kind the engine does
not support, so the exporter keeps the action inert and reports it per placement
("retained inert with its nested action"). Running the nested action would both need that
actor kind and hand out a device the official server charges for.

**Verification boundary.** `./gradlew build` plus `testUnit` for
`WildwoodsShrubTest`, `RocketBlockButtonTest`, `OneTimeButtonTest`, `SceneActionsTest`,
`ContentManagerTest`, `OpeningGateContentTest` and `MapEnemyCoverageTest` pass. Two fresh
`-PdeploymentOutput` trees import the Wildwoods path byte-identically. Nothing was watched
on screen: this environment still cannot open a GL window, so "the bush breaks" and "the
button stops the blocks" are content- and simulation-level facts, not a client observation.

**Trap paid for: `prepareContent` now refuses against an existing `dist/`.** The committed
`content/_internal/provenance/actor-rules.properties` digest is not in
`content/_internal/default-source.properties`' `owned.` history, and `refreshContentManifest`
deliberately keeps owned-only paths unchanged, so a plain `./gradlew build` stops with
"Customized content conflicts with bundled defaults" for that file the moment it changes.
Both commits were verified with `-PdeploymentOutput` into a disposable tree instead of
touching `dist/`. The owner's real deployment needs a fresh candidate build (or a manifest
history refresh) before it will accept the new rules file.

## Phase 5 — items and projectiles (`e5f60a53`, `d9ba48f6`, `428d6a6c`, `14b1c9ee`, `eb3104af`; two of three items)

1. [x] Tile elevation: `collision.bin` version 3 carries the client's own per-floor tile
   elevation, so a thrown lift publishes `floorZ + height` and lands on the floor
   (`e5f60a53`, proven by `ThrownLiftFloorTest`).
2. [x] `Bullet` and the Bomb Shell: the projectile wire kind already existed; what the
   shell needed was its `SignalStart` land action, which the exporter now publishes
   (`d9ba48f6`, `14b1c9ee`, proven by `BombShellLandTest`). The same handler export
   reopened and closed Phase 4's #18: the rocket blocks' native `state.2.action` launches
   their `Bullet` (`428d6a6c`, `eb3104af`, proven by `RocketBlockRocketsTest`).
3. [ ] Heat Bubble: **skipped, open decision 1.** No such actor exists in the installed
   client's actor configs or in `content/`, so homing would be invented (see notes; the
   evidence that would settle it is recorded there).

Acceptance: a thrown pot follows the raised floor, a landed Bomb Shell spawns its native
bullet and that bullet detonates with the client's damage and impulse, and Ironclaw's
rocket blocks fire again. **All three met, and two of them now on screen:** `explore-shell 337`
throws the shell with the stock attack button and requires its authored landing to spawn
`Dynamic/Lift Objects/Parts/Bomb Shell (Bullet)` (it lands at the knight's own feet, with
before/after captures), and `explore-rocket 320` receives the trap's rocket `Bullet` in the
client's subscribed world. The thrown-pot elevation is still simulation-level only
(`ThrownLiftFloorTest`).

### Phase 5 notes

**Elevation (#4).** The floor height was never missing from the client, only from our
packs: a scene's layout authors a tile elevation per floor cell, and `collision.bin`
version 3 now stores it (`MapCollision.floorElevation`, `SceneCollision.floorElevationAt`).
Scene 337 has 16 275 floor cells, histogram `{1:108, 2:30, 3:1078, 4:35, 5:231, 6:5092,
7:146, 8:117, 9:1326, 12:7609, 13:72, 15:237, 17:34, 18:117, 19:12, 21:31}`; the tile at
(6,0) is 12 and at (2,0) is 6, which is what the test asserts. The client draws a lift at
`elevation * elevation_scale`, and the installed build's `rsrc/config/tudey/` directory is
empty, so nothing overrides the compiled default: `com.threerings.tudey.util.p.hl(1)`
returns 0.5 and `hl(2)` returns 1.0, i.e. the accessor multiplies by 0.5. It is persisted
once, as `player.elevation-scale: 0.5` in `content/shared/combat.yml`, because it is a
property of the client, not of a map. `LiftSystem` starts a throw at
`floorZ + player.lift-height`, clamps the fall to the floor, lands on it, and puts a dropped
lift on it too; a cell with
no floor tile keeps elevation 0, so nothing changes where the client had nothing to say.
Old packs read as elevation 0 (`MapCollisionCodec` versions 1 and 2), so no shipped map
silently changed.

**Bullet and the Bomb Shell (#5).** The shell is a `DungeonLift` (speed 5, throw time 1 ms,
fall speed 10, fuse 1500, throwable, thrown collision 512/1) whose single handler is a
`HandlerConfig$SignalStart` around `Compound[SpawnActor(Dynamic/Lift Objects/Parts/Bomb
Shell (Bullet))]`; the part is a `DungeonActorConfig$Bullet` (fuse 750, speed 12,
`startMoving`, circle .4, collision 512/mask 141) that detonates with
`DamageRegionFromPoint` (mask 129, the client-evaluated Bomb Base +10 amount, reacting
flags 2, and a level 2 impulse of 4 units over 500 ms). Two things were in the way. The
exporter only accepted `HandlerConfig$Signal` as a lift's land action, so a `SignalStart`
shell would have landed silently; it now accepts either form and **refuses** a lift that
authors two, rather than picking one. And the pot family's land graph is already served by
`PotSystem` from the captures, so the same rule file keeps the native graph out of the
content (`actor.<config>.land-action=engine`, reported per lift in the import report) —
otherwise a landed pot would smash, and apply its torch or slick, twice.

**Ironclaw's rockets (#18), reopened and closed.** Phase 4 refused this because the rocket
is a native `Bullet`; the wire kind was in fact already implemented (`SceneActorWire`
`BULLET`, `SceneShots`), so the missing half was the trigger. Ironclaw's rocket block is a
`Trap` whose handler is a `DungeonHandlerConfig$TrapState`, i.e. an action the client runs
when the trap enters a state: on `state = UP` it runs
`Conditional(Tagged("")) { SpawnActor(rocket, Type=Fire) } else { same, Type=Normal }`.
`SceneLogic` already tracked the state and set the flags for it; it now also runs an
exported `state.<ordinal>.action` on the change, and the exporter publishes that graph only
when every node in it is executable — an unsupported leaf is named in
`native/import-report.txt` instead of landing in content as an inert no-op. The guard is
`ConditionConfig$Tagged` with a blank tag: a tagged condition selects the actors carrying
that tag, a blank tag names none, so the guard is statically false and the else branch is
what runs. Both authored branches spawn the same rocket and the placement authors
`Fire Probability 0.0`, so that reading is outcome-insensitive here; leaving it unresolved
would have stalled the whole state action. `RocketBlockRocketsTest` requires the block to
launch exactly when the scene raises it (the `DOWN` and later-cycle groups stay silent),
checks the native fuse 8000, speed 3.5, mask 133 and the hazard detonation on every launch,
requires a live bullet on the wire for each raised block, and requires a second launch on
the block's next cycle. **Boundary:** the rockets' damage scales are carried in the payload
but no test kills a monster with one, and at the phase the test samples a few raised
blocks start their muzzle inside their own collidable, where the existing muzzle rule
detonates the rocket on the spot — that rule is shared with every other projectile, not new
here.

**Not verified: the whole thing on screen.** No graphical scenario has been run for this phase,
so "the pot sits on the platform", "the shell detonates" and "the rocket flies" are simulation-
and content-level facts. The rockets' speed, the shell's detonation and the floor heights are the
client's own numbers; their appearance is not. (The `Couldn't create window` failures first
blamed here were an inherited `LD_LIBRARY_PATH`, not a missing GLX; the client renders.)

**Heat Bubble (#12) — skipped, and what would settle it.** The name matches no actor in
the installed client: `rsrc/config/actor.dat` (the client's actor config snapshot, gzip
after an 8-byte header) holds 5 434 distinct slash-bearing config name strings and the only
bubble-bearing ones are
`Monster Attacks/Shield Bubble`, `Character/NPC/Monster/Gremlin/Parts/Bubble Shield` and the
`Dynamic/Help Bubble` family, while the heat-bearing ones are the Ember Wells, the Ember
consumables and the Heat treasure rows. No bundled map places an actor by that name either,
and `content/` has never contained one, so there is nothing to make less jerky. Settling it
needs one of: the exact config name the owner's client shows (its actor config path, e.g.
`Dynamic/...` or `Character/NPC/Monster/...`), or the scene id/floor name it was seen on
plus the monster it was attacking. With either, the plan already written here applies —
per-tick homing with turn-rate-limited facing instead of snapped rotations — and it can be
proved against that floor instead of guessed.

**Verification commands for this phase.**

```sh
./gradlew build -PdeploymentOutput=/tmp/p5build --offline
./gradlew testUnit -PunitTests=BombShellLandTest,RocketBlockRocketsTest --offline
./gradlew testUnit -PunitTests=RocketBlockButtonTest,ThrownLiftFloorTest,SceneFloorTest,MapCollisionTest --offline
./gradlew compileMapsFromSource -PgameDir="<install>" -Ponly=ancient_generator -PreplaceMaps -PdeploymentOutput=<disposable>
```

Both re-imports were run twice into disposable deployment trees and compared with `diff -r`
(byte-identical); `scripts/check-map-import-determinism.sh` was not used because it builds
into `dist/`, which still carries the manifest conflict recorded in the Phase 4 notes, so
every build and test above ran with `-PdeploymentOutput` into a disposable tree.
`SharedMechanicsTest` fails at `baa16a98` as well (`ancient_generator`'s `shared` list has
no `mechanics` key, so the shared merge never runs); it is pre-existing and was not
touched.

## Phase 6 — town and lobby (`74da26c4`, `3ca254fb`, `6eb9e9d1`; sharding still open)

1. [x] Haven's stale instance id: `SceneRegistry` allocates template place ids from 1..139 in
   allocation order instead of pinning `nextOid = 10`, so a fresh Haven instance is the first
   allocated id and not 10 (`74da26c4`, proven by `SceneInstanceIdTest`). `instances: 1` is
   unchanged; **the sharding policy stays open decision 2** (see notes for what each option
   costs).
2. [x] Mission Lobby: the import binds its two station kinds and its console, the console's
   `mission` command is in the controller-action allowlist, and the lobby → mission floor
   advance was already landed and is re-verified (`3ca254fb`, `6eb9e9d1`; proven by
   `MissionLobbyConsoleTest`, `MissionRouteSessionTest` and `MissionFloorSessionTest`).

Acceptance: a fresh Haven instance id is not 10 and the Mission Lobby can start a mission
floor. **Both met at content, codec and session level; nothing was seen on screen.**

### Phase 6 notes

**Instance ids (#22).** The pin was a leftover constant, not a policy: the constructor allocated
the entry template first, so Haven took 10 on every start and the number meant nothing. Template
places now draw 1..139, which is the range the catalogue's 128-instance cap needs, and the
allocator refuses rather than colliding with the private-interior range (140..499), the
interior-party fixture ids (500 + interior oid = 640..999) or client objects (1000+). What the
id *looks like* on retail is worth one honest caution: the KnightWire evidence bundle's Haven
session records `instanceId` 1 for the town and 0 for interiors (`local/sniffed/`, file
`evidence/protocol/session-f23559ab-…-chunk-000001.jsonl`), which a single Haven instance makes
indistinguishable from "the first allocated place id", and sharding would decide which reading
survives.

**Open decision 2 — still open, now with a price tag.** Shard by population: set
`instances: N` in `content/maps/town/haven/map.yml`, `SceneRegistry.destination` already spreads
worlds by `worldId % N`, and `instanceId` becomes the shard number the client's instance-select
list shows; the cost is N times Haven's tick and body memory against a solo-friendly population,
plus a bug report every time a friend lands on another shard unless the client's own instance
list is trusted to explain it. Keep one instance: today's behaviour, and the id becomes a stable
"1". Nothing in this phase chooses between them; the allocation is the only part that was ever
mechanical.

**What the lobby was missing (#23), and what it now serves.** The stock scene 351 places
`Shop/Mission/Lobby Vendor` (a `Treasure/Mission/Items` table that still keeps one seeded sample),
`Shop/Haven/Alchemy`, an `Arsenal Zone` and `Dynamic/Misc/Interact Node/Force Client Action (No
Limit)`. The import dropped all three interactions: the two shops were
`ShopActionConfig$OpenShop` / `CraftActionConfig$OpenCrafter` scene actions, which the exporter
reported as unsupported, and the console's command was never read. `3ca254fb` follows a
`HandlerConfig$Reference` into its parameterized handler, binds a native station action as
`town-kind` (the Town catalogue's kinds *are* those class names), and binds
`ActionConfig$ForceClientAction` as `interaction-command`; the console's command lives on the
placement's `Command` parameter, whose declared path is
`implementation.placeable["Action Handler"]["Action"].action.command`, so the placement threads it
to the actor it spawns. `6eb9e9d1` serves both: a command prompt is interactive, the press is
answered with the native `ControllerAction` message to that one connection (placed props source it
with `EntityKey$Entry`, actors keep their published identity), and a mission-lobby floor serves
its authored station kinds like a town. The command vocabulary is
`InteractionState.CONTROLLER_COMMANDS`, shared by content loading and the codec so a
non-dispatchable command cannot be authored; `mission` was added for this console, and the client
handles it at `projectx.client.dv.a(Object, String, Object)` (it opens the mission panel).

**Lobby → mission floor was already there.** `MissionFloorSessionTest` drives
351 → 380 → 382 → 384 through the authored elevator and settles once; `MissionRouteSessionTest`
shows the gate start forcing 351. Both were re-run against the new content and still pass, so this
phase added no second path.

**Boundaries.** The lobby's vendor is still one seeded sample of `Treasure/Mission/Items`
(`native/import-report.txt`, seed 20261127): rolling that table needs an item-table kind the
engine does not have. The Arsenal Zone keeps its `Unsupported handler at 623 / 1..3` lines — its
`SetEquipPolicy` intersections stay client-side policy, unchanged by this phase. Re-imports are
byte-identical (two fresh `-PdeploymentOutput` trees, `diff -r`), the regenerated `mechanics.yml`
is not committed, and the content manifest was refreshed for the changed map. **Nothing was
watched on screen**: this environment still cannot create a GL window, so "press the console and
the mission panel opens" is a content/codec/session fact, not an observation. The `mission`
scenario in `scripts/graphical-test.sh` is the check the owner can run on a machine with a GPU.

**Verification commands for this phase.**

```sh
./gradlew build -PdeploymentOutput=/tmp/p6build --offline
./gradlew testUnit -PunitTests=SceneInstanceIdTest,MissionLobbyConsoleTest,InteriorRegistryTest,SceneCatalogTest --offline
./gradlew testUnit -PunitTests=MissionFloorSessionTest,MissionRouteSessionTest,TownServicesSessionTest,ConfettiSessionTest --offline
./gradlew testUnit -PunitTests=SceneActionsTest,SceneEntitiesTest,SceneConversationBindingTest,ContentManagerTest --offline
TORTODRONE_DEPLOYMENT=<jar> ./gradlew compileMapsFromSource -PgameDir="<install>" \
    -Ponly=mission_lobby -PreplaceMaps -PdeploymentOutput=<disposable>   # twice, then `diff -r`
```

`compileMapsFromSource` compiles `scripts/compat` probes against the JAR at
`TORTODRONE_DEPLOYMENT` (default `dist/tortodrone.jar`); with a stale `dist/` the probe compiles
against old classes and fails on a new symbol, which is a trap worth remembering.

## Phase 7 — Gloaming Wildwoods (`f32a010f`, `9e52f496`; the evidenced parts, three refusals)

Bramble placeables, thorn damage, Snarbolax parts, enemy spawn actions. Last, because it
needs loot, traps, blocks and actor export. Phase 4 refused the thorns on a wrong premise;
the correction is in the Phase 4 notes below.

1. [x] Brambles and thorn damage: the thickets are placeables, not actors, and each one's
   native intersection handler now lands as a `SceneHazard` the scene applies
   (`f32a010f`, `9e52f496`; proven by `WildwoodsThornsTest`).
2. [x] Enemy spawn actions: the floors' `ActivateMonster` tables resolve through the native
   depth bands instead of refusing, so the Path, the Ruins and the Lair place their authored
   monsters (`f32a010f`; proven by `WildwoodsSpawnTest`).
3. [x] The Snarbolax: the Lair's tagged `Trigger/Repeat Action` restores its boss activation
   and the boss arrives through the monster spawn path (`f32a010f`; proven by
   `WildwoodsSpawnTest`).
4. [ ] Snarbolax parts: refused, the scene spawns a `DungeonActorConfig$Bullet` and neither
   `SceneActions` nor `SceneShots` has a path for a scene-triggered bullet (see notes).
5. [ ] The Lair's boss loot: refused, `Treasure/Monster/Beast/Snarbolax Loot` roots in a
   `SpawnTableConfig$CompoundEntry` the table model does not carry (see notes).

Acceptance: the parts with evidence work — a knight inside a thicket's authored shape takes
the native hazard damage on the authored refractory, and every Wildwoods floor places the
monsters its spawn tables name, including the Lair's boss. **Met at content and scene-runtime
level; nothing was seen on screen.** The parts without evidence
are refused with their native config and action named below.

### Phase 7 notes

**The thickets (#25, the thorns) are placeables.** Phase 4 searched the *actor* group
(`--list thorn`, `--list bramble`) and found nothing, which was the wrong group: the three
floors author three placeables — `Dynamic/Hazards/Bramble thicket/Bramble 1x1, 01` (53 on
the Path), `Bramble 1x1, 02` (51) and `Bramble 3x3, 01` (3) — and the Ruins and the Lair use
the first two as well (52 and 5 in total; `native/scene.dat`, counted by the research probe's
placement dump; the committed counts are in each `native/bindings.json`). Each one's single
handler is a `com.threerings.tudey.config.HandlerConfig$Intersection` — `mask` 65535,
`refractoryPeriod` 0, `HandlerConfig$DefaultShape` with expansion 0 — around
`DungeonActionConfig$DamageRegion` whose damage is `DamageConfig$DepthScale` on the
`Hazard/Hazard Base -20` table and whose region is `RegionConfig$Default` (expansion 0,
`TargetConfig$Source`); the prop's models are `world/dynamic/traps_n_hazards/thicket/*` with
`wrapping_brambles.png`.

The import publishes each as a `kind: SceneHazard` placement carrying the prop's own resolved
`shape` as the sensor, the mask, the refractory in milliseconds and the resolved damage.
`SceneEntities.hazardRegion` intersects that shape with each player's body (per-player
refractory through `SceneClock`) and applies the damage action; `SceneTick` calls it before
the actor sensors. A hazard never becomes an actor, so the actor counts, the one-claimant
pickup invariant and `SceneActionsTest`'s retained-actor predicates are untouched.

**Boundaries on the hazard.** The exported damage is the client's own resolution:
`FireCatalogExport.readAction` runs `DamageConfig$DepthScale.a(manager, 0, rarity,
MEDIUM)`, which is why content carries `DamageConfig$Normal {amount 5.0, flags 8, limiter
NONE, shouldReact true, majorReact false}`. That is the depth-0 value; the exporter has no
floor depth in hazard context, so a deeper floor's scale is not re-applied — recorded, not
guessed. Refractory 0 against `SceneScheduler.CADENCE_MILLIS = 50` means one hit per tick,
which is what `WildwoodsThornsTest` asserts (a hit, then the next tick bites again, and a
knight 40 units away is untouched) rather than an invented interval.

**Spawns: the tables were the gap, not the placements.** Scene 380 places 17
`Character/Monster/Generic/Single Spawn` and 24 `Wave Spawn` markers — `PlaceableConfig$Marker`s
derived from `Trigger/One Time Action` — and each `SignalStart` runs `Conditional(Tagged(""))`
→ `DungeonActionConfig$ActivateMonster` with the placement's own `spawnTable`. The exporter
required a single `SpawnTableConfig$ActorEntry` root and reported `Unsupported monster
activation table root`, so no Wildwoods floor placed a monster. It now resolves the native
roots: a `DepthListEntry` root (bands at depth 0/9/19, `bottomLimit`/`topLimit` 0.05, per-band
weight from the native logramp `f.a(DepthEntry)`), a `RandomEntry` root (weight 3000 plus a
weight-1 entry tagged `_rareM`) audited as a weighted choice, and a `TableEntry` root that
rebinds a named spawn table. Band selection re-implements
`SpawnTableConfig$DepthListEntry.ew(int)` and refuses if its result disagrees with the
client's own `list.ew(depth)` bands, so a drift cannot silently change which monster a floor
spawns; every resolution is reported ("Resolved monster activation table Monster/Single
Family/Beast/Scaled - Wolver to band 0 for the floor's depth 5"). The Path resolves 41 tables
(Wolver 18, Gun Puppy 8, Spookat 5, Dust Zombie 3, Lumber 2, Alpha Wolver 2, Silkwing 1,
class-variant Silkwing 1, Chromalisk 1), the Ruins 46, the Lair 1. `WildwoodsSpawnTest` drives
a wave tag through `SceneEntities` and asserts one monster per marker of the tag, each at its
marker, alive at the native health it was exported with (Wolver `40.0`), in the spawning
activity.

**The Snarbolax is a table, not a marker.** The Lair (384) places no monster marker: entry
1828 is a `Trigger/Repeat Action` tagged `spawn boss` whose `ActivateMonster` names the table
`Monster/Single Family/Beast/Scaled - Snarbolax`, resolving to
`Character/NPC/Monster/Boss/Snarbolax/Snarbolax` in band 0 at the Lair's depth 7, so the boss
arrives through the ordinary monster path and keeps the family rule that answers the tag its
defeat trigger watches (`WildwoodsSpawnTest`). `Snarbolax, Watcher` was already imported.

**Refused: the Snarbolax's Rush part.** `Character/NPC/Monster/Boss/Snarbolax/Parts/Snarbolax,
Rush` is a `com.threerings.projectx.dungeon.config.DungeonActorConfig$Bullet` (`fuse` and a
`detonationAction`; the decompiled class is in the local client decompile as
`dungeon/config/DungeonActorConfig$Bullet`) spawned by `ActionConfig$SpawnActor` on
`HandlerConfig$SignalStart` entries 4486 and 4775 of the Path and 2 of the Ruins, reported as
`Unsupported complete scene handler at 4486 / 0: Unsupported scene spawn actor
Character/NPC/Monster/Boss/Snarbolax/Parts/Snarbolax, Rush: Unsupported scene spawn actor`.
`SceneActions.Spawn` admits a native Monster, a cosmetic or destroy-on-hit Block, a party
Switch platform and a heat Pickup and nothing else (`SceneActions.java`, the `Spawn`
constructor), and `SceneShots` runs `FireCatalog.Action` graphs for a shot a weapon or a
native UP action fired, so a scene-triggered bullet actor has no path through either. Adding
one would invent the bullet's lifecycle, so it stays refused until the native scene-bullet
evidence exists.

**Refused: the Lair's boss loot.** Entry 467 (a `TableSpawn` of
`Treasure/Monster/Beast/Snarbolax Loot`) reports `Unsupported scene table
Treasure/Monster/Beast/Snarbolax Loot: Unsupported monster activation table root`: that
table's root is a `SpawnTableConfig$CompoundEntry` (the boss token plus Crowns and Heat
tables) and the table model carries `TableEntry`, `ActorEntry` and `RandomEntry` only. The
boss therefore dies without its authored loot; wiring it needs a compound-table model, not a
sampled entry.

**Refused: one stripped activation.** Entry 1358 on the Path is an `ActivateMonster` whose
`spawnTable` is literally null in the cached scene (the placement dump prints
`"spawnTable":null`), reported as `Native monster activation without a spawn table`. There is
nothing to resolve, and a substitute would be invented.

**Unchanged by this phase** (same lines before and after the re-import): five
`Block/Mineral/Generic {stc}` startup tables per floor are sampled instead of rolled, six
`Treasure/Block/Treasure Block Base` placements per floor are sampled for the same reason
(`Unimplemented block damage action`), and the Path still reports
`HandlerConfig$Reference` / `IntersectionStart` / `IntersectionStop` at one trigger.

**Verification commands for this phase.**

```sh
./gradlew build -PdeploymentOutput=/tmp/p7build --offline
./gradlew testUnit -PunitTests=WildwoodsThornsTest,WildwoodsSpawnTest,ContentManagerTest,SceneActionsTest --offline
./gradlew testUnit -PunitTests=SceneEntitiesTest,WildwoodsShrubTest,RocketBlockRocketsTest,MapEnemyCoverageTest,MonsterCatalogTest --offline
for m in shadow_wildwoods_path shadow_wildwoods_ruins shadow_wildwoods_snarbolax; do
    TORTODRONE_SKIP_BUILD=1 scripts/check-map-import-determinism.sh "$m"
done
```

The regenerated `mechanics.yml` is not committed, the content manifest was refreshed for the
three changed maps, and `scripts/check-map-import-determinism.sh`'s skip-build path needed its
stale `-x serverJar` fixed to `-x buildServer` (`26f1ccee`) before it could run at all.

## Phase 8 — legacy item entries (done, `366e6bf9`, `9042ca64`; owner report, 2026-11-27)

`docs/content.md` ("Client/server item gaps") already records five definitions the
installed client cannot render or equip: `Weapon/Handgun/Fiery Diskgun`, `Weapon/Handgun/
Static Diskgun`, `Weapon/Handgun/Celestial Orbitgun (OLD)`, `Weapon/Handgun/Overcharged
Mixmaster (OLD)` and `Weapon/Sword/Amputator (Calibur)`. They stay pinned so the catalog
hash and migration history hold. They are reference data, not supported content.

Owner's refinement: they must also be **invisible outside that reference**, and the
custom gameplay built on them must go.

1. [x] Mark them in content (a `legacy: reference-only` flag on the item record) instead of
   relying on the documentation paragraph, so tooling can act on it (`366e6bf9`; proven by
   `LegacyItemGapTest`, which now requires the flag on exactly the recorded five).
2. [x] Hide flagged entries from the WebUI item picker, grant forms and any catalog listing;
   refuse granting them server-side with a fixed message (`366e6bf9`; proven by
   `LegacyItemPolicyTest`, which walks the `catalogue`, `items`, `item`, `item-grant` and
   `equipment` routes).
3. [x] Retire the custom behaviour: the deliberate Diskgun deviation (one Mixer-disk
   projectile, 2-enemy pierce for a normal shot, full pierce when charged) is gone together
   with `DiskgunPolicy` and its pierce budget (`9042ca64`; `docs/content.md` no longer
   documents it as live).
4. [x] Rewrite that test as a policy test: `DiskgunPierceTest` became `LegacyItemPolicyTest`,
   which proves flagged entries cannot be granted, equipped or listed, that every weapon
   resolves only its own authored fire graph, and that the pinned catalogue digest and the
   five reference records are unchanged.

Acceptance: no legacy entry reachable through the WebUI or any admin grant; the stock
handguns behave exactly as authored; the reference records still load and validate. **Met at
content, WebUI and scene-runtime level; nothing was seen on screen.**

### Phase 8 notes

**The marker is administrator metadata, not part of the published entry.** The five records
keep their bindings in `content/_internal/item-bindings.json`, their readable entries in
`content/items/weapons.yml`, their controls in `content/shared/combat.yml` and their forge
rows in `content/town/progression.yml`; nothing was deleted, renumbered or re-bound. The new
key sits on the YAML record (`legacy: reference-only`, the only accepted value, owned by
`ItemFields`), and `ItemYaml` collects the flagged configs into `ItemCatalog` beside the
labels and display names rather than into `ItemCatalog.Entry`. That is deliberate: the pinned
`catalog-baseline.json` digest is taken over the *written* entry, so a serialized flag would
have moved the hash and the migration history with it. `LegacyItemPolicyTest` re-writes the
whole 9,355-entry catalogue and compares the digest, which is the check that keeps a future
refactor from "simplifying" the flag into the entry.

**Hiding is one predicate, refused in one place.** `ItemCatalog.search` and `page` skip
reference-only records, which covers the WebUI catalogue, the item picker, the slot grant
forms and the console `items` search in one edit; `AdminViews.items(slot)` filters the slot
branch that bypasses search, `AdminService`'s `items` route filters its own listing, and
`AdminViews.item` reports `grantable: false` with the fixed reason so a deep link cannot
advertise a grant the server will refuse. `ItemCatalog.require` is the single gate every
grant path uses — console `giveitem`, the WebUI `item-grant` route, `equipment` with a grant
and the character/administration grants — and it refuses with
`Reference-only legacy item: it stays in the pinned catalogue and cannot be granted, equipped
or listed`. `inspect` and `items info` still resolve the exact config, which is what the
reference records are for and what `RestorationCombatTest` exercises.

**What was retired.** `DiskgunPolicy` remapped the two Diskgun configs onto the live
Orbitgun/Mixmaster shot graph, collapsed `MultiSpawnPrespawned` to its first child, forced
the orbital disk to stay in its outward phase and gave the shot a pierce budget
(`SceneWeapons.Run`, `SceneShots.Shot`, `Pose`). All of that is gone: `SceneWeapons.attack`
now resolves `catalog.find(start.config(), start.activity())`, `SceneShots.destroy` always
detonates as the stock fuse does, and `Pose` carries no pierce state. Every branch was gated
on a `PiercePolicy` that was `NONE` for every other weapon, so no live weapon gained or lost
behaviour; the eight combat regressions listed below were run to prove it rather than
asserted. What the reference records still fire is their own authored carrier: activity 292
spawns `Bullet/Handgun/Parts/Mixer/Parts/Mixer (Core Bullet)` plus its native startup
orbitals, while the live Orbitgun spawns its authored two-disk volley and four charged disks.

**Where a reference record can still be reached.** A hand-edited shop, depot, box or mail
definition that names one of the five would still load: those validators ask
`Entry.grantable()`, which is a property of the entry and cannot see a catalogue-level flag,
and no shipped definition names a legacy config. No WebUI route can produce such a
definition any more, so this is content-authoring risk, not a reachable path; it is recorded
here instead of widening the phase into the shop, depot, box and mail stores.

**Verification commands for this phase.**

```sh
./gradlew build --offline
./gradlew testUnit -PunitTests=LegacyItemGapTest,LegacyItemPolicyTest,SparseContentTest,ItemCatalogTest,ContentManagerTest --offline
./gradlew testUnit -PunitTests=SceneWeaponsTest,RestorationCombatTest,EnemyItemStatusTest,BombShellLandTest,ShieldActionsTest,VortexBombTest,PetCombatTest,RocketBlockRocketsTest --offline
./gradlew testUnit -PunitTests=WebGearTest,ItemGrantTest,AdministrationTest,AdminServiceTest --offline
env -u LD_LIBRARY_PATH /usr/bin/node --test src/test/webui/*-test.mjs
```

The content manifest was refreshed for the changed `content/items/weapons.yml`; no catalog,
combat, progression or fire file changed. The browser `polish` acceptance group now expects a
live Celestial Orbitgun in weapon slot 7, because a fixture can no longer own a Fiery Diskgun.

## Phase 9 — scene coverage at scale (in progress: two batches landed)

The long pole, and deliberately last: import preserved scenes in batches (one batch per
commit), each batch gated by the Phase 0 determinism check and the Phase 0b census. A batch
is accepted when the map's `import-report.txt` shows no new unsupported leaves that the
phase list does not already track, and one isolated graphical scenario loads it.

Steps:

1. [x] Settle where a zone comes from, because `map.yml` cannot be compiled without
   `zone-id`/`zone-name` and a cached scene establishes neither by itself. Both are derived
   from evidence now (see notes), never typed: `zone-name` is the scene's own name bundle key,
   `zone-id` is `ZoneUtil.qualifyZoneId(2, levelId)` for the reference level row whose
   `defaultSceneId` is that scene. A scene no level row names is refused.
2. [x] Export the installed client's cached scenes into `map-sources/<name>/` and read each
   `import-report.txt` against the bundled reports before committing anything. Nine of the
   fourteen cached ids are not bundled (281, 327, 328, 330, 349, 361, 374, 376, 442); five
   (1, 2, 294, 351, 398) already are.
3. [x] Batch 1: scene 327 `terminal_1`. Determinism PASS, census 18/18, no untracked leaf.
4. [x] Batch 2: scene 376 `jigsaw_valley_the_jade_tangle`, the only other cached scene whose
   report adds no untracked leaf. Determinism PASS, census 19/19.
5. [ ] Refused or deferred, with their missing evidence in the notes: 442 (no level row, so
   no zone), 349 and 374 (the exporter refuses them), 328, 361, 330 and 281 (each adds one
   unsupported leaf the bundled reports do not carry).
6. [ ] **Graphical acceptance is unverified for every batch.** The host renders fine once
   `LD_LIBRARY_PATH` is cleared (`env -u LD_LIBRARY_PATH DISPLAY=:0`), but of these batches only
   scene 337 (`ancient_generator`) has been run: `explore 337` passes, while 376, 327 and the
   deferred floors have not been walked yet, so the second half of the acceptance criterion is
   still open.

### Phase 9 notes

**Zone ownership: derived, not typed.** A cached scene gives a scene id and its own name key,
so the phase first asked what else exists:

- `zone-name` is the scene's own name. `LevelSceneConfig` inherits `ProjectXSceneConfig.name`,
  which the exporter already pins as `native/metadata.properties` `name`
  (`%dungeon:m.<internal id>`). Every bundled level map carries exactly that value as its
  `zone-name` (`ancient_generator`, both `ironclaw_*`, `mission_lobby`, the three
  `shadow_wildwoods_*` floors), so a new floor copies the key it was exported with.
- `zone-id` is not in the client at all. `javap` on `LevelSceneConfig` shows tile, spawn and
  loot caches only — no zone field — and `zoneId` exists solely on `PlayerObject`,
  `PartyObject`, `Whereabouts$Online` and `ZoneSummary`, i.e. it is whatever the server tells
  the client. The one evidence-backed rule is the one `docs/MAP-PIPELINE.md` already states
  for `mission_lobby`: a level zone is `ZoneUtil.qualifyZoneId(2, levelId)`
  (`zoneType << 24 | zoneId`, verified against the library source). The reference level table
  (`deployed-levels.tsv`, the `levels` rows of the owner's last pre-deploy dump) names each
  scene as `defaultSceneId` against a `levelId`. Eight bundled maps carry a level-type zone
  id and six of them reproduce exactly (111, 113, 114, 159, 160, 161 for scenes 320, 324, 351,
  380, 382, 384); the two that do not are covered next.
- The two other bundled level maps are Haven sub-areas (`hall_of_heroes`, `laboratory`), and
  they carry the Haven zone (`1`, `%town:m.haven`) rather than a zone of their own — the same
  treatment a Haven-linked floor would get.
- Neither exception is a rule to copy. `ancient_generator` carries 173, which that table now
  gives to another level (189 serves the scene, and live traffic shows the official server
  using `(2,332)` for scene 337); `crash_site` carries a type-3 mission zone (`50332041`) taken
  from the 2026-09-10 capture. The number is a server allocation, not a client fact: the same
  capture shows scene 294 served at `(2,288)` while this tree keeps it in the Haven zone
  (`1`), and the Rescue Camp exactly as this tree has it (`(1,5)` for scene 217, `(1,6)` for
  218). Anything that *does* depend on the number — chat channels, zone summaries — groups by
  whatever we send, so a new floor only has to be consistent with our own table.
- Consequence for the owner: a new floor's zone id is our numbering of *the level that serves
  it*, so if the reference table is re-derived, zone ids can move. A scene with no `levels`
  row stays refused instead of being assigned one.

**Accepted: `terminal_1` (scene 327, version 367, `%dungeon:m.terminal_1`, zone 33554551,
level 119).** The stock scene is the Clockwork Terminal crossroads behind the Haven terminal:
seven supported actors and no hostiles — the `Dynamic/Elevator/Next Floor`, a help bubble
carrying `m.terminal_1`, two heal pads, an Arsenal Box, the Traveler terminal shop and the
Spiral Quartermaster. Arrival is the authored `Dynamic/Elevator/Start Platform` at
`(0.5, 6.5)`, entrance 275; no `spawn-x`/`spawn-y` and no `depth` were supplied, because no
mission route places the scene and the arrival was unambiguous.

Its `import-report.txt` adds no untracked leaf. Each line was checked against the bundled
reports:

| Report line | Verdict |
|---|---|
| `Sampled startup spawn table Special Encounter/Terminal Traveler … (Unsupported monster activation table root)` | tracked: Phase 0 step 1's sampling mechanism, and the same reason string already appears in bundled reports |
| `Unsupported complete area handler at 298 / 0: Unsupported scene action com.threerings.tudey.config.ActionConfig$Conditional` | tracked: the same action class and reason are refused in `ancient_generator`'s report; only the handler position (area instead of scene) is new |
| `Unresolved conversation for placed NPC 293: Shop/Haven/Spiral Quartermaster` | tracked: the report's documented localization category, same shape as the Rescue Camp's eight |
| `Restored archived PawnLogic area guard at 298 / 0`, `Bound native station OpenShop …`, `Bound native actor interaction Interact …` | restores/bindings, not refusals (`Restored … area guard` appears 80 times in bundled reports) |

Verified: `scripts/check-map-import-determinism.sh terminal_1` PASS (two imports
byte-identical), `scripts/content/scene-census.py … --check` PASS (18 maps, all inventoried,
450 missing), `validateContent` (18 maps), `build`, and the tests listed at the end of this
section. **No graphical run: nothing was seen on screen.**

**Accepted: `jigsaw_valley_the_jade_tangle` (scene 376, version 361,
`%dungeon:m.jigsaw_valley_the_jade_tangle`, zone 33564780, level 10348).** A Sky-Islands
floor: 313 supported actors, 94 bindings, no NPC conversation and no portal trigger, arrival
at the authored Start Platform `(1.5, -11.5)`, entrance 1245. The floor is not reachable yet:
no bundled route places it (`axes_of_evil` places the mission variant
`jigsaw_valley_the_jade_tangle_axesofevil`, a different level), so it was imported without a
`depth` and its 31 monster activation tables resolve at band 0. When a route does place it,
the floor has to be re-imported with its route depth or its monsters keep the depth-zero band.

Its report also adds no untracked leaf. The 85 bound bramble thickets, 32 One Time Action
restores, five PawnLogic area guards, the `HandlerConfig$IntersectionStart`/`IntersectionStop`/
`Reference` refusals, the seven sampled `Treasure/Block/Treasure Block Base` blocks, five
sampled `Block/Mineral/Generic` nodes, six stripped signal names, one Gold door and the single
native null startup actor are all shapes the bundled reports already carry. Two lines are new
*instances* of a tracked class rather than new classes:

| Report line | Verdict |
|---|---|
| `Unsupported complete scene handler at 1122 / 0: Unsupported scene table Treasure/Crowns/Scaled Crown: Unsupported monster activation table root` (7×) | tracked: both halves are already refused elsewhere — the crown table in the Phase 0/1 sampling notes and the `Unsupported monster activation table root` reason in 87 bundled lines |
| `Deferred scene actor template spawn_N: Character/NPC/Monster/Gremlin/Parts/Dead Gremlin; retained death graph, other actor handlers still require separate verification` (4×) | tracked: this is the documented cyclic-template deferral (`docs/MAP-PIPELINE.md`), and the template is published with the map; the line exists so the report does not claim parity |

`MapEnemyCoverageTest` confirms every hostile this floor places resolves to exactly one
supported catalogue type (Retrode, Scuttlebot, Gun Puppy, Lumber, and the Gremlin
Mender/Thwacker/Demo/Scorcher families), which is the floor-level guard that no monster was
silently dropped.

Verified: `scripts/check-map-import-determinism.sh jigsaw_valley_the_jade_tangle` PASS,
`scene-census --check` PASS (19 maps, all inventoried, 449 missing), `validateContent`
(19 maps), `build`, and `testUnit` with MapEnemyCoverageTest, LazyMapLoadTest,
SceneCatalogTest, ContentManagerTest, SceneSimulationTest and MapCollisionContentTest all
PASS. **No graphical run: nothing was seen on screen.**

**Refusals in this batch, with the missing evidence.**

- **442 `%dungeon:m.punkin_king`** — no `levels` row names scene 442, so its level (and with it
  the zone id) cannot be established; the scene's own name key is only half of the pair. No
  import was attempted, and no zone id was invented. Evidence needed: a level row whose
  `defaultSceneId` is 442, or a live capture showing the zone the official server uses.
- **349 `%dungeon:m.emberlight`** — the exporter refuses it: `Expected exactly one native
  default entrance, found 2` (`Dynamic/Elevator/Haven` and `Dynamic/Elevator/Next Floor
  (Subtown)`). Picking one is a routing decision, so no `spawn-x`/`spawn-y` was supplied.
  Evidence needed: which arrival the floor is meant to use.
- **374 `%dungeon:m.jigsaw_valley_perimeter_promenade_2`** — the exporter fails during
  extraction with `Empty config argument name`, before any import report exists. Evidence
  needed: the native config argument name the packed scene lost.

**Deferred: an import report exists, but it adds an unsupported leaf.** These four would have
compiled; they were stopped on the report, not on the zone:

| Scene | New unsupported leaf (the rest of its report is tracked) |
|---|---|
| 281 `%dungeon:m.concrete_jungle_totem_trouble_2` | 83 `Unsupported native intersection hazard … Unsupported native intersection action com.threerings.tudey.config.ActionConfig$Compound`; also two `Dynamic/Monster Objects/Grim Totem` spawns. Needed: the compound hazard action (Phase 4/7 senses damage inside a shape; this one is a `Compound` of them). |
| 330 `%dungeon:m.terminal_1` (`terminal_1_d23`) | the same `ActionConfig$Compound` hazard action (8×) plus four `Unsupported elevator routing variant retained idle: Dynamic/Elevator/Shadow Lair`. Needed: the compound hazard action and a Shadow Lair routing decision. |
| 328 `%dungeon:m.terminal_core` | one `Unsupported complete area handler … ProjectXActionConfig$UnlockAchievement`, plus four `Unsupported interaction … ActionConfig$Conditional` (the conditional is the tracked class; the achievement action is not). Needed: an achievement action or a decision to drop it. |
| 361 `%dungeon:m.aurora_isles_stone_grove` | one `Unsupported complete scene handler … Dynamic/Lift Objects/Gold Key: Unsupported scene spawn actor`. Needed: the Gold Key lift object as a supported actor. |

Each of the four is otherwise clean on the zone question and needs exactly one missing
native action or actor, so whoever adds that leaf can land them without reopening it.

## Evidence bundle

The owner's KnightWire export (`KnightWire-evidence-NormalGameplay+SupplyDepotDiscounts.zip`)
is ground truth for wire shapes and observed values. Read `/tmp/kw-evidence/README.md`
first; only `indexes/*.json`, `reports/*.json` and `manifest.json` are extracted there, the
JSONL chunks stay in the zip. Use it to confirm what the retail client received for a
class of message before implementing that phase (effects, chat, pickup claims, item use,
camera state, scene payloads). It carries no drop odds and an empty NPC category, so it
does not validate rates or NPC behaviour.

## Verification commands

```sh
./gradlew build --offline
./gradlew testUnit -PunitTests=MonsterApproachTest,HealthBoxLootTest --offline
env -u LD_LIBRARY_PATH /usr/bin/node --test src/test/webui/*-test.mjs   # WebUI
./gradlew compileMapsFromSource -PgameDir="/home/n0rule/.local/share/Steam/steamapps/common/Spiral Knights" \
    -Ponly=ancient_generator -PreplaceMaps --offline
scripts/check-map-import-determinism.sh ancient_generator               # two imports, identical bytes
scripts/graphical-test.sh explore ancient_generator                     # one scenario only
```

Traps when importing:

- `map-sources/` is untracked; a shipped map must be staged from
  `content/maps/<type>/<name>/native/scene.dat` plus a `map.yml` built from
  `native/metadata.properties` (`id`, `type`, `zone-id`, `zone-name`).
- `compileMapsFromSource` writes into `dist/content`, not `content/`. After a run, a later
  `prepareContent` refuses because the deployment map differs from source; delete the
  regenerated `dist/content/maps/...` directory before rerunning.
- Never run the full `testAll` suite for this work; it needs owner authorization.

## Open decisions

1. **Which enemy the "Heat Bubble" is** (name or the floor it was seen on). Neither the
   installed client's actor configs nor `content/` has such an actor; only Shield Bubble,
   Bubble Shield and Help Bubble exist, and no bundled map places one. #12 stays unfixed.
2. **Haven: shard by population, or keep one instance.** Half settled: the stale
   `nextOid = 10` pin is gone and instances get ordinary allocated ids, so #22 no longer
   reproduces. Whether Haven should shard by population is still open; Phase 6 notes record
   what each option costs.
3. **Whether a large generated-content diff per import phase is acceptable.** Practice so
   far: one commit per batch (Phase 9) and one commit per content re-import group (Phase 1,
   Phase 3). Worth an explicit ruling before Phase 9 imports in bulk.

## Plan revisions

- `bd294fc8`, `9b34a9dd` — Phase 9 opened with two coverage floors (`terminal_1` 327 and
  `jigsaw_valley_the_jade_tangle` 376) and, more importantly, with the zone question answered
  from evidence instead of a typed pair: `zone-name` is the scene's own name key and
  `zone-id` is `ZoneUtil.qualifyZoneId(2, levelId)` for the reference level row that serves
  the scene. 442 has no such row and is refused; 349/374 are refused by the exporter; 328,
  330, 361 and 281 each add one unsupported leaf the bundled reports do not carry. Neither
  batch has graphical acceptance yet; the "no GLX here" note that stood here was wrong (see
  [Development](development.md#opening-the-real-client-for-a-graphical-check)), and only scene
  337 has since been walked.
- `c58130e6`, `6a79c2c7`, `d54b49d4`, `ed0e0fd9` — Phase 0 closed. Table sampling, YAML key
  order and reflected field order were three separate sources of drift; the staged map is
  re-imported and its per-map `mechanics.yml` is reconciled away.
- `5f742817` — content layering rule; loot is a shared table, not per map.
- `25c3fe29` — scene depth is a first-class loot input.
- `9f362702` — legacy item audit recorded once, with the test that pins it.
- `366e6bf9`, `9042ca64` — Phase 8 turned that audit into content: the five records carry
  `legacy: reference-only`, the catalog (not a paragraph) hides and refuses them, and the
  invented Diskgun saw is gone with its test. The marker stays outside the written entry
  on purpose, so `catalog-baseline.json` and the migration history keep their digests.
- `e5f60a53`, `d9ba48f6`, `428d6a6c`, `14b1c9ee`, `eb3104af` — Phase 5 kept two of three
  items. Elevation, the Bomb Shell and Phase 4's refused #18 are done; #12 stays open
  because the installed client holds no actor by that name.
- `74da26c4`, `3ca254fb`, `6eb9e9d1` — Phase 6 landed the id allocation, the lobby import and the
  controller-command path. It deliberately did not answer Open decision 2: the pin was a stale
  constant, not a sharding policy, so removing it needed no choice; `instances: 1` still stands.
- `26f1ccee`, `f32a010f`, `9e52f496` — Phase 7 closed the Wildwoods spawns, the thickets and
  the Lair's boss, and corrected Phase 4's thorn refusal (thickets are placeables, so the
  actor-group search could not have found them). It refused three things with their native
  configs named rather than approximating them: the Snarbolax's Rush `Bullet` part, the
  Lair's `CompoundEntry` loot table, and one activation whose `spawnTable` the client
  stripped. The `-x serverJar` exclusion in the determinism script was stale and had to be
  fixed before any import check could run.
- `1e2d6427`, `bd6d2e7b` — Phase 4 stopped after the bushes and the Stop Rockets button:
  the rockets need a verified `Bullet` wire kind, the cog walls have no client-side link
  left, and the spike seal needs its failing trigger identified before anything is latched.

## Agent prompt

Paste this to an agent working in this checkout.

```text
You are implementing docs/bugfix-roadmap.md in /home/n0rule/Projects/Tortodrone, a Java 25
clean-room server for the unmodified Spiral Knights client. Read these first, in this order:
AGENTS.md (project rules), docs/bugfix-roadmap.md (the plan), docs/content.md,
docs/enemies.md, docs/development.md. Then check git log -5 and git status.

Rules that are not negotiable
- Follow AGENTS.md. Never modify the installed client, real preferences, running servers or
  owner data; never commit client assets, captures or build output; never push or rewrite
  branches without the owner's approval.
- Work the phases in order. Phase 0 (deterministic imports) blocks everything; do not start
  Phase 1+ until two consecutive imports of the same scene are byte-identical.
- One logical change per commit, on the current branch, descriptive message. Do not bundle a
  content re-import with a runtime change.
- Verify what you can prove: ./gradlew build, then focused tests with
  ./gradlew testUnit -PunitTests=Name,Name. Never run testAll (owner authorization only).
  Run one isolated graphical scenario (scripts/graphical-test.sh) only for client-visible
  phases, and state plainly when something was not verified.
- Respect the content layering: maps carry placements, shared content carries behaviour. If a
  fix would need copying into a second map, put it in the shared layer instead.
- Never invent gameplay. Client config, the evidence bundle and the refusal lists are the
  only sources for tables, weights and behaviour. When evidence is missing, record a refusal
  in the roadmap instead of guessing.

Per phase
1. Re-read the phase entry and the diagnosis checklist. Confirm the root cause in code before
   editing; the phase notes record causes already established, do not re-derive them.
2. Make the smallest change that satisfies the phase's acceptance criterion, with a focused
   regression test in the project's standalone-main style (src/test/java, package-private
   access is fine).
3. Run the focused tests plus ./gradlew build.
4. Update docs/bugfix-roadmap.md: move the item's Status row, tick the phase steps, and add
   any new finding to "Beyond the report" or the phase notes.
5. Commit. Report one line per change: what, why, how verified.

Known traps (already paid for, do not rediscover)
- Imports are nondeterministic today: the client resolves random spawn-table placements and
  the exporter bakes the pick, so never diff two imports without Phase 0 done.
- compileMapsFromSource writes to dist/content; a later prepareContent refuses until the
  regenerated dist map directory is removed. map-sources/ is untracked and needs a map.yml
  built from native/metadata.properties.
- Do not "fix" the spike-seal softlock by ignoring retained dead actors in SceneTick's
  remaining predicate; SceneActionsTest proves that retention is load-bearing.
- The five legacy item configs stay pinned (see content/_internal/provenance/legacy-items.txt
  and LegacyItemGapTest). Do not grant, list or equip them, and do not delete them: they
  carry `legacy: reference-only` in content, `ItemCatalog.require` refuses their grants, and
  that marker must stay out of the written entry or `catalog-baseline.json` moves.
- The local research archive is reference material: cite its file names, never commit its rows.
- The KnightWire evidence bundle cannot enumerate un-implemented messages (its index holds 17
  presents-level classes only); use it for values and packet shapes.

Start with Phase 0. Report progress after each committed phase and stop for review if a phase
needs a decision listed under "Open decisions".
```
