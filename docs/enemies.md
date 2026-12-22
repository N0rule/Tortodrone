# Enemy families and stock roster

Data inventory of monster families and enemy descriptions in the installed stock client, plus how Tortodrone's monster catalogue, scheduling, waves, and admin spawns work. Listing a stock enemy does not imply full gameplay, AI, or reward parity.

Verified against client build: `20261218170451`.

## Families

`com.threerings.projectx.dungeon.data.Theme` defines six combat monster families (plus separate status themes): `SLIME`, `BEAST`, `UNDEAD`, `FIEND`, `GREMLIN`, `CONSTRUCT`. Entries under `Monster/No Family/...` have no family theme.

## Stock roster

Display names come from `rsrc/i18n/monster.properties`. Separate client configs (elemental variants, Overtimer, Alpha/Rabid, Golden, Mk tiers) are listed individually; abstract `(Base)` templates, unshipped dev entries, and the 8 training/utility entries (`Training Bag` × 7, `Training Target`) are excluded.

| Family | Count |
| --- | ---: |
| Slime | 45 |
| Beast | 26 |
| Undead | 46 |
| Fiend | 29 |
| Gremlin | 33 |
| Construct | 40 |
| No Family (combat) | 34 |
| **Total** | **253** |

| Family | Enemies |
| --- | --- |
| **Slime** | Baby Mimic, Ice Queen, Royal Jelly, Companion Cube, Germ Drop, Glop Drop, Power Drop, Snow Drop, Spice Drop, Ice Mini, Blast Cube, Giant Toxoil, Ice Cube, Impostocube, Jelly Cube, Oiler, Quicksilver, Rock Jelly, Sloom, Sloombargo, Soul Jelly, Super Blast Cube, Toxigel, Toxilargo, Toxoil, Ultra Blast Cube, Void Gel, Jelly Green Giant, Jelly Green Mini, Giant Lichen Colony, Large Lichen Colony, Lichen, Lichen Colony, Treasure Mimic, Tentacle, Caustic Polyp, Compound Polyp, Polar Polyp, Polyp, Royal Polar Polyp, Royal Polyp, Shadow Polyp, Silver Polyp, Slick Polyp, Royal Mini |
| **Beast** | Alpha Ash Tail, Alpha Frostifur, Alpha Voltail, Alpha Wolver, Rabid Alpha Wolver, Rabid Snarbolax, Snarbolax, Chromalisk, Chromalisk Whelp, Electrolisk, Kleptolisk, Salamander, Tundralisk, Virulisk, Blech Bunny, Dust Bunny, Jolt Bunny, Snow Bunny, Toast Bunny, Perma-Frostifur, Ash Tail, Frostifur, Rabid Wolver, Void Wolver, Voltail, Wolver |
| **Undead** | Almirian Royal Guard, Almirian Shadow Guard, Bomb Gourdling, Bombie, Burning Bombie, Freezing Bombie, Choking Bombie, Surging Bombie, Margrel, Deadnaught, Burning Deadnaught, Frozen Deadnaught, Vile Deadnaught, Static Deadnaught, Gourdling, Grim Gourdling, Grim Scarab, Grimalkin, Chilling Howlitzer, Howlitzer, Shocking Howlitzer, Smoking Howlitzer, Vile Howlitzer, Phantom, Punkin King, Grave Scarab, Pale Scarab, Plague Scarab, Silver Scarab, Sun Scarab, Slag Guard, Almirian Crusader, Black Kat, Bloogato, Hurkat, Mewkat, Pepper Kat, Spookat, Statikat, Carnavon, Droul, Dust Zombie, Frankenzom, Frozen Shambler, Slag Walker, Void Zombie |
| **Fiend** | Arkus, Darkfire Lord Vanaduke, Lord Vanaduke, Blarful, Blarful Overtimer, Devil-IT, Devil-IT Overtimer, Devilite, Devilite Overtimer, Firebrander, Firebrander Overtimer, Layoafer, Layoafer Overtimer, Pit Boss, Yesman, Firegut, Gorgo, Guster, Storm Belly, Waster, Beryl Greaver, Greaver, Humbug, Jade Greaver, Pearl Greaver, Ruby Greaver, Maulos, Silkwing, Trojan |
| **Gremlin** | Darkfang Demo, Ironclaw Demo, Tenderfoot Demo, Groat, Herex, Gremlin Choker, Gremlin Cooler, Gremlin Jumper, Gremlin Knocker, Gremlin Lighter, Darkfang Mender, Ironclaw Mender, Tenderfoot Mender, Blazing Mortafire, Gremlin Mortafire, Icy Mortafire, Static Mortafire, Toxic Mortafire, Razwog, Darkfang Scorcher, Gremlin Incinerator, Grinchlin Scorcher, Ironclaw Scorcher, Tenderfoot Scorcher, Sputterspark, Ghostmane Stalker, Grinchlin Stalker, Darkfang Thwacker, Grinchlin Thwacker, Ironclaw Thwacker, Tenderfoot Thwacker, Void Thwacker, Warmaster Seerus |
| **Construct** | Battlepod, The Big Iron, Red Roarmulus Twins, Roarmulus Twins, Collector, Gold Puppy, Gun Puppy, Love Puppy, Plasma Dog, Red Rover, Rocket Puppy, Sick Puppy, Slush Puppy, Sparky, Electreant, Ironwood Sentinel, Lumber, Redward, Silversap, Vilewood, Void Lumber, Cryo Knight, Firo Knight, Mecha Knight, Poison Knight, Volt Knight, Hotrode, Isotrode, Retrode, Sleetrode, Voltrode, Brumabot, Cinderbot, Hazbot, Scuttlebot, Surgebot, Shufflebot, Tentacle, Tortodrone, Tortodrone (Corrupted) |
| **No Family** | Batterbot, Creep Cake, Mini Creep Cake, Current Cake, Dread Velvet, Apocrean Harvester, Fire Soul, Frozen Soul, Lost Soul, Poison Soul, Static Soul, Freed Soul, Void Soul, Sage Shankle, Golden Sage Shankle, Golden Sharp Shankle, Golden Dark Shankle, Golden Shankle, Sharp Shankle, Dark Shankle, Shankle, Swarm Seed, Swarm Turret, Wheel Launcher, Bog Wisp, Dream Wisp, Golden Bog Wisp, Golden Dream Wisp, Golden Storm Wisp, Golden Volcanic Wisp, Golden Winter Wisp, Storm Wisp, Volcanic Wisp, Winter Wisp |

**Roster notes:**
- Bosses stay under their family (Snarbolax / Beast, Royal Jelly & Ice Queen / Slime, Roarmulus Twins / Construct, Lord Vanaduke / Fiend, Margrel / Undead).
- Some display names differ from config names (e.g., `Soldier of Almire` → Almirian Crusader, `Mimic` → Treasure Mimic, `Harvester` → Apocrean Harvester, `Gold Gun Puppy` → Gold Puppy, `Perma Frostifur` → Perma-Frostifur; corrupted Tortodrone shares the display name Tortodrone).

## Generated catalogue (`content/monsters/`)

- `catalog.json` — read-only generated catalogue covering all 253 entries (parsed once at startup and shared across scenes), recording source SHA-256 digests (`actor.dat`, `description.dat`, `projectx-config.jar`).
- `catalog.sha256` — SHA-256 digest of `catalog.json`; mismatches fail startup.
- `overrides.yml` — the only hand-authored file (AI scheduling knobs only, never stats).

Supported types carry native stats (`health`/`health-scale`, `speed`, `targeted-speed`, `activate-time`, `react-time`, `death-time`, `min-react-percent`, `turn-rate`, `show-health`, `defense.*`), attack graphs, and deterministic archetypes. Unsupported types list their exact failing client action kinds and cannot be spawned or referenced.

| Family | Types | Supported | Unsupported |
| --- | ---: | ---: | ---: |
| Beast | 26 | 25 | 1 |
| Construct | 40 | 37 | 3 |
| Fiend | 29 | 29 | 0 |
| Gremlin | 33 | 33 | 0 |
| No Family | 34 | 31 | 3 |
| Slime | 45 | 33 | 12 |
| Undead | 46 | 34 | 12 |
| **Total** | **253** | **222 (87.7%)** | **31** |

Unsupported reasons (fail-closed exporter workstream): `DamageTarget` (6), `ImpulseTarget` (6), `StartConversation` (1), `RotateActor` (1), `Switch` (1), `TableSpawn` (1), `ConditionConfig$Action` chains (2), missing actor configs (8), and relative-fire shape differences (5).

### Regenerating

```sh
./gradlew buildServer
java -cp dist/tortodrone.jar scripts/build/StockTools.java monster-roster "/path/to/Spiral Knights" /tmp/monster-roster
java -cp dist/tortodrone.jar scripts/build/StockTools.java monster-catalog "/path/to/Spiral Knights" /tmp/monster-catalog --catalog
```

Review the output (must be deterministic/byte-identical on repeat runs), update `content/monsters/catalog.{json,sha256}`, then run `./gradlew validateContent` and `./gradlew testUnit -PunitTests=MonsterCatalogTest`.

### Scheduling overrides (`overrides.yml`)

Only four keys are accepted per monster type ID (unknown IDs, duplicate keys, unknown fields, or stat/timing fields fail startup; explicit placement fields still win over overrides):

```yaml
monsters:
  darkfang_demo:
    activation-radius: 12   # 1–512
    leash-radius: 20        # 1–1024, >= activation-radius
    think: alert            # dormant | alert | engaged (minimum band)
    archetype: bomber       # one of the six scheduling policies
```

## Runtime simulation and scheduling

- **Prepared actor sharing:** `world/PreparedActor` parses and caches immutable specs in a weak-keyed cache so spawning multiple instances shares the attack/script graphs while `SceneEntities.Entity` keeps only per-instance mutable state.
- **Activation & think ladder:** monsters run in three bands — `DORMANT` (stays published, staggered ticks plus cheap player distance check), `ALERT` (reacquires on policy cadence), and `ENGAGED` (full per-tick movement and attacks). Any landed hit forces `ENGAGED` for 5 s. Pursuit closes to the shortest usable attack reach while the drawn mode's range decides firing. Scripted tutorial actors, party-follow motion, and in-progress attacks are never paused. At most **32 monsters** are engaged simultaneously per scene.
- **Archetypes:** assigned deterministically from exported action graphs (`stationary` if no attacks, `summoner` if actor spawn, `bomber` if bomb projectile, `ranged-kiter` if other projectile, else `melee-chaser`). `boss-scripted` is applied only via `overrides.yml` and capped at **6 types** (Darkfire Lord Vanaduke, Lord Vanaduke, Margrel, Roarmulus Twins, Royal Jelly, Snarbolax). Checked by `MonsterArchetypeTest`.

| Policy | Activation | Leash | Dormant (ms) | Alert (ms) | Engaged (ms) | Repath (ms) |
| --- | ---: | ---: | --- | ---: | ---: | ---: |
| `melee-chaser` (default) | 32 | none | 1000–1999 | 250 | 50 | none |
| `ranged-kiter` | 40 | none | 1200–2199 | 200 | 50 | none |
| `bomber` | 20 | 24 | 1200–2199 | 250 | 50 | 250 |
| `summoner` | 48 | none | 1400–2399 | 300 | 50 | 500 |
| `stationary` | 20 | none | 1000–1999 | 500 | 50 | none |
| `boss-scripted` | 64 | none | 1000–1999 | 100 | 25 | none |

- **Leash & despawn:** opt-in via `leash-radius` (default only on `bomber`). Leaving the leash drops the target, walks home along a bounded path, and heals at `leash-heal`/s; taking damage overrides the leash for 5 s (`MonsterLeashTest`). Wave/generation despawns skip death actions and immediately cancel queued actions, status pulses, claims, and lifts.

## Placements, waves, and administrative spawns

All three entry points validate against `content/monsters/catalog.json` and enforce scene caps (**64 live monsters**, **32 engaged**, **4 wave spawns per tick**):

1. **Map placements (`actors.yml`):** add `monster-type: <id>` to an existing native actor alias (e.g. `companion_cube_1_1: { monster-type: companion_cube }`). Validation rejects unknown/unsupported types, non-monster actors, or mismatched actor configs. Load-time expansion supplies the attack graph, timing, and default archetype while preserving placement identity, position, and explicit overrides (`monster-movement` and `attack.*.blended` are honored). The three Crash Site scripted tutorial Spiral Knights have no monster roster entry and remain embedded specs.
2. **Runtime waves (`MonsterGroup` / `SceneEntities.addWave`):** code/controller state (not YAML) specifying a catalogue type, 1–16 walkable anchors, `total`, `maxAlive`, `intervalMs`, optional `respawnDelayMs`, optional `onCleared` signal, and scene generation. `addWave` validates all inputs up front; `SceneEntities.generation(next)` drops stale waves and actors immediately (`MonsterWaveTest`).
3. **Administrative spawns (`/spawn` and F3 Actor Spawner):** accept a catalogue type ID, native description config, or native actor config; validate all-or-nothing (type support, walkable position, count/radius bounds, 64-monster cap); recheck GM permission from storage on every call; and refuse town scenes (`MonsterSpawnAdminTest`, `AdminServiceTest`).

**Encounter checklist:** verify every type is supported in `catalog.json`, anchors are walkable outside static collision, `maxAlive`/totals are bounded, `overrides.yml` uses only scheduling keys (≤ 6 `boss-scripted`), and a focused test + stock-client load succeed.

## Perception, path budget, spatial index, and observability

- **Line-of-sight cache:** reused up to 150 ms unless the target moves > 0.5 units or the monster takes damage (pathfinding candidate points always test fresh collision).
- **Pathfinding budget:** at most **4 A\* searches per tick** sharing a **12 ms wall-clock slice** (first search always admitted), with a 50 ms per-actor repath floor and a bounded **128-entry** overflow queue (drops/counts oldest on overflow).
- **Spatial index:** per-scene 2-unit uniform grid bucketing entities by conservative extent and returning candidates in entity insertion order for sight blockers, `entitySegment`/`moveEntity` obstacles, and `statusPulse` targets. `SpatialIndexDifferentialTest` asserts bit-identical state against the linear scan across every bundled map. `MonsterPerfTest` checks the 64-monster dormant (~0.05 ms/tick) and 64-engaged + 8-player (~5 ms p99) budgets.
- **Metrics:** `SceneSimulation.metrics()` and `/admin/<secret>/api/status` expose per-scene observational counters (`total`, `awake`, `engaged`, `byType`, `spawned`, `despawned`, `pathSearches`, `pathQueued`, `pathDropped`, `pathFailures`, `tickP50Millis`, `tickP99Millis`, 256-sample tick window), shown on WebUI Overview and logged every 30 s in debug mode. `MonsterSoakTest` verifies counter and cap consistency over 30 simulated minutes with 64 monsters and 8 observers.

## Source and derivation

Family/enemy names derive from `rsrc/config/description.dat` (`Monster/<Family>/...`), `projectx-config.jar!/rsrc/i18n/monster.properties`, `rsrc/config/actor.dat` (`Character/NPC/Monster/<Family>/...`), and `javap` on `com.threerings.projectx.dungeon.data.Theme` in `projectx-pcode.jar`. No client files are checked into this repository.
