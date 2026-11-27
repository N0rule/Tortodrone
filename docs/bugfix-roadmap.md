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
| 3 | No speech bubbles on mission maps | Phase 3 |
| 17 | Camera stuck after Razwog cutscene | Phase 3 |
| 8 | No spawn VFX | Phase 3 |
| 10 | Pre-placed coins not pickable | Phase 1 |
| 11 | ~99 % of enemies drop no loot | Phase 1 |
| 13 | Green treasure boxes inert | Phase 1 |
| 26 | Mineral crystals drop nothing | Phase 1 |
| 15 | Recon modules not interactable | Phase 2 |
| 21 | Snipes and Lab Slime Pet inert | Phase 2 |
| 9 | Spike wall re-seals, softlock | Phase 4 |
| 18 | Ironclaw rockets dead, boxes missing | Phase 4 |
| 19 | Stop Rockets button dead | Phase 4 |
| 20 | Cog toggle walls dead | Phase 4 |
| 24 | Wildwoods bushes indestructible | Phase 4 |
| 25 | Wildwoods thorns, Snarbolax, no spawns | Phase 4, then 7 |
| 4 | Thrown pots fly to the map bottom | Phase 5 |
| 5 | Bomb Shell behaves like a statue | Phase 5 |
| 12 | Heat Bubbles jerky | Phase 5 |
| 22 | Haven always instance 10 | Phase 6 |
| 23 | Mission Lobby non-functional | Phase 6 |

Most of the unfixed list is one cause: `scripts/compat/SceneContentExport.java` exports
only `HandlerConfig$Startup` and plain `StatefulProp` placeables, so the native handler
chains for loot, interaction, switches, traps, chat and behaviour never reach
`content/`. Imported definitions alone do not prove gameplay support.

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

## Plan revisions

- `5f742817` — content layering rule; loot is a shared table, not per map.
- `25c3fe29` — scene depth is a first-class loot input.

## Phase 0 — reproducible imports (do this first)

Nothing later is reviewable until imports are deterministic.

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

1. Stop sampling placement tables at export time. Emit the table (a runtime roll) or a
   deterministic representative that is marked as one. Scope: `sceneTableAction`,
   `sceneTableEntry`, `singleSceneTableActor` in `SceneContentExport`.
2. Add a determinism check: import `ancient_generator` twice, require identical bytes.
   `ancient_generator` is already staged in `map-sources/ancient_generator/`.
3. Record known drift: a fresh import adds `mechanics.yml` and reorders NPC keys versus
   the committed content. Treat `content/` as canonical and reconcile deliberately.

Acceptance: two consecutive `compileMapsFromSource` runs produce no diff; `validateContent`
and the map tests pass.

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

## Phase 1 — loot

Runtime and export both, or loot stays invisible to the engine.

1. Runtime: `TableSpawn` / `TableSpawnPerMember` as a fire-graph kind, resolving entries
   from a named shared table. Per-member awards need a real transaction —
   `SceneSpawns.pickup` refuses party item claims outside a solo instance because a claim
   has one claimant today. Do not weaken that invariant; add the per-member path.
2. Export: the monster's native `HandlerConfig$Shutdown` resolves to a loot *size*, and
   the catalogue stores `loot: small|medium|large`; the graph itself lives in
   `content/loot/monster.yml`. Treasure blocks and mineral nodes reference
   `content/loot/blocks.yml` the same way. Crowns and embers stay `pickup-item` rules in
   `actor-rules.properties`. A map therefore gains drops without inheriting a table, and a
   new floor that places the same bush or monster works with no import change at all.
3. Depth: stop collapsing bands. Record each floor's depth in `map.yml`/metadata, export
   depth-listed tables as bands rather than the depth-zero pick, and pass the scene depth
   into loot and health resolution.
4. Content: re-import `ancient_generator` first (pinned opening floor, smallest risk),
   then `ironclaw_assembly`, then the Wildwoods floors.
4. Rates come from the client config (`Treasure/Monster/*`, `Treasure/Block/Treasure,
   Normal`, `Treasure/Mineral/*`). The KnightWire bundle has no loot odds and no Pickup
   records, so it cannot confirm rates.

Acceptance: a deterministic unit test per table shape, then one floor where monsters,
a green box and a mineral node all pay out.

## Phase 2 — interaction and NPCs

1. Bind `PlaceableConfig$Prop/StatefulProp` carrying `ProjectXHandlerConfig$Interaction`
   and map `StartConversation`, `CreateItem`, `SetObjective`. Same work unlocks recon
   modules and the Mission Lobby stations.
2. Export `ActorConfig$Agent.behavior`; allow `Agent`-kind actors to wander, follow and be
   talked to (Snipes, Lab Slime Pet).

Acceptance: interact with a recon module and with the Lab pet in one isolated graphical
run.

## Phase 3 — presentation

1. `ActorChat` effect end to end: exporter → `SceneEffect` → `SceneActorWire` → client.
   This is the speech-bubble mechanism; mission maps currently send nothing.
2. Camera: export `switch-states`/`startup-state` and resolve the native
   `config.argument.Set Tag`, so a stateful cutscene camera returns to the knight.
3. Spawn VFX: export native monster stats (health, speed, activate-time, targeting) into
   `content/monsters/catalog.json`; set `activity = 3` at creation for every spawn path;
   fire the stock `particle/fx_spawn_monster` model. The same catalogue gap currently
   makes wave and `/spawn` monsters inert (health 0).

Acceptance: a mission floor shows a speech bubble, the camera returns after the dialogue,
and a spawned monster plays its creation animation.

## Phase 4 — map mechanics

1. Switch export: `switch-mode`, `switch-states`, `state.N.tag/signal` → cog toggle walls
   and the Stop Rockets button.
2. Trap export: sensors and `state.N.action` → moving rockets, hazard lifetime, pad
   regeneration for respawnable boxes.
3. Block export: `damage-action` → breakable bushes and damaging thorns.
4. Spike seal: add a per-source once latch for Spawn-Activate in the importer (or export
   `signal-stop` from `IntersectionStop`). Do **not** "fix" it by ignoring retained dead
   actors in `SceneTick`'s `remaining` predicate: `SceneActionsTest` proves that retention
   is what makes an all-target removal fire exactly once.

Acceptance: Ancient Generator's gate stays open after the wave is cleared; Ironclaw's
walls, rockets and button work; a Wildwoods bush breaks.

## Phase 5 — items and projectiles

1. Export tile elevation (or derive floor Z from `collision.bin`) so a thrown lift
   publishes `floorZ + height` and lands on the floor. Today it publishes only
   `player.lift-height`, so pots are drawn below the map on every raised layer.
2. Add a `Bullet` actor kind plus Bomb Shell's land action: thrown like a pot, flies like
   a rocket (`Dynamic/Lift Objects/Parts/Bomb Shell (Bullet)`, speed 12, fuse 750),
   detonates on impact with its native damage region and impulse.
3. Heat Bubble: the actor appears in neither the installed client nor our content — first
   establish which enemy the owner means, then add per-tick homing with turn-rate-limited
   facing instead of snapped rotations.

## Phase 6 — town and lobby

1. Haven: decide the policy (real sharding by population versus simply not reusing id 10),
   then change `SceneRegistry` (`nextOid = 10`) and `content/maps/town/haven/map.yml`
   (`instances: 1`).
2. Mission Lobby: station kinds, the mission menu tab in `KnightCodec.controllerAction`'s
   allowlist, and lobby → mission floor advance.

## Phase 7 — Gloaming Wildwoods

Last, because it needs loot, traps, blocks and actor export: Bramble placeables, thorn
damage, Snarbolax parts, enemy spawn actions.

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

1. Which enemy the "Heat Bubble" is (name or the floor it was seen on).
2. Haven: shard by population, or keep one instance but stop pinning id 10.
3. Whether a large generated-content diff for an import phase is acceptable, or each map
   must land in its own commit.

## Phase 8 — legacy item entries (owner report, 2026-11-27)

`docs/content.md` ("Client/server item gaps") already records five definitions the
installed client cannot render or equip: `Weapon/Handgun/Fiery Diskgun`, `Weapon/Handgun/
Static Diskgun`, `Weapon/Handgun/Celestial Orbitgun (OLD)`, `Weapon/Handgun/Overcharged
Mixmaster (OLD)` and `Weapon/Sword/Amputator (Calibur)`. They stay pinned so the catalog
hash and migration history hold. They are reference data, not supported content.

Owner's refinement: they must also be **invisible outside that reference**, and the
custom gameplay built on them must go.

1. Mark them in content (a `legacy: reference-only` flag on the item record) instead of
   relying on the documentation paragraph, so tooling can act on it.
2. Hide flagged entries from the WebUI item picker, grant forms and any catalog listing;
   refuse granting them server-side with a fixed message. The WebUI currently offers every
   catalog entry, which is how a Fiery Diskgun can still be handed out.
3. Retire the custom behaviour: `docs/content.md` describes a deliberate Diskgun deviation
   (one Mixer-disk projectile, 2-enemy pierce for a normal shot, full pierce when charged).
   With the item unrenderable that behaviour is dead weight; `DiskgunPierceTest` asserts an
   invented mechanic, not the stock game.
4. Rewrite that test as a policy test: flagged entries cannot be granted, equipped or
   listed, and the combat catalog no longer selects the deviation for any live weapon. Keep
   one fixture proving the pinned definitions still parse, so the hash stays stable.

Acceptance: no legacy entry reachable through the WebUI or any admin grant; the stock
handguns behave exactly as authored; the reference records still load and validate.
