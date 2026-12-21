# Enemy families and stock roster

This reference lists the monster families and every enemy description entry
shipped in the installed stock client. It is a data inventory, not a statement
that Tortodrone implements these monsters, their AI, attacks, rewards or scenes.
Imported names do not establish gameplay support.

Client build: `20261110044614`.

## Families

The client's `com.threerings.projectx.dungeon.data.Theme` enum defines six
monster families plus separate status themes:

`SLIME`, `BEAST`, `UNDEAD`, `FIEND`, `GREMLIN`, `CONSTRUCT`.

Entities filed under `Monster/No Family/...` have no family theme. The stock
training bags confirm the six-family split.

## Roster

Display names below are the client's own localized names from
`rsrc/i18n/monster.properties`. Variants that are separate client configs are
listed separately. `(Base)` family templates and training/utility entries are
excluded; see the notes.

| Family | Count |
|---|---:|
| Slime | 45 |
| Beast | 26 |
| Undead | 46 |
| Fiend | 29 |
| Gremlin | 33 |
| Construct | 40 |
| No Family (combat) | 34 |
| **Total** | **253** |

| Family | Enemies |
|---|---|
| **Slime** | Baby Mimic, Ice Queen, Royal Jelly, Companion Cube, Germ Drop, Glop Drop, Power Drop, Snow Drop, Spice Drop, Ice Mini, Blast Cube, Giant Toxoil, Ice Cube, Impostocube, Jelly Cube, Oiler, Quicksilver, Rock Jelly, Sloom, Sloombargo, Soul Jelly, Super Blast Cube, Toxigel, Toxilargo, Toxoil, Ultra Blast Cube, Void Gel, Jelly Green Giant, Jelly Green Mini, Giant Lichen Colony, Large Lichen Colony, Lichen, Lichen Colony, Treasure Mimic, Tentacle, Caustic Polyp, Compound Polyp, Polar Polyp, Polyp, Royal Polar Polyp, Royal Polyp, Shadow Polyp, Silver Polyp, Slick Polyp, Royal Mini |
| **Beast** | Alpha Ash Tail, Alpha Frostifur, Alpha Voltail, Alpha Wolver, Rabid Alpha Wolver, Rabid Snarbolax, Snarbolax, Chromalisk, Chromalisk Whelp, Electrolisk, Kleptolisk, Salamander, Tundralisk, Virulisk, Blech Bunny, Dust Bunny, Jolt Bunny, Snow Bunny, Toast Bunny, Perma-Frostifur, Ash Tail, Frostifur, Rabid Wolver, Void Wolver, Voltail, Wolver |
| **Undead** | Almirian Royal Guard, Almirian Shadow Guard, Bomb Gourdling, Bombie, Burning Bombie, Freezing Bombie, Choking Bombie, Surging Bombie, Margrel, Deadnaught, Burning Deadnaught, Frozen Deadnaught, Vile Deadnaught, Static Deadnaught, Gourdling, Grim Gourdling, Grim Scarab, Grimalkin, Chilling Howlitzer, Howlitzer, Shocking Howlitzer, Smoking Howlitzer, Vile Howlitzer, Phantom, Punkin King, Grave Scarab, Pale Scarab, Plague Scarab, Silver Scarab, Sun Scarab, Slag Guard, Almirian Crusader, Black Kat, Bloogato, Hurkat, Mewkat, Pepper Kat, Spookat, Statikat, Carnavon, Droul, Dust Zombie, Frankenzom, Frozen Shambler, Slag Walker, Void Zombie |
| **Fiend** | Arkus, Darkfire Lord Vanaduke, Lord Vanaduke, Blarful, Blarful Overtimer, Devil-IT, Devil-IT Overtimer, Devilite, Devilite Overtimer, Firebrander, Firebrander Overtimer, Layoafer, Layoafer Overtimer, Pit Boss, Yesman, Firegut, Gorgo, Guster, Storm Belly, Waster, Beryl Greaver, Greaver, Humbug, Jade Greaver, Pearl Greaver, Ruby Greaver, Maulos, Silkwing, Trojan |
| **Gremlin** | Darkfang Demo, Ironclaw Demo, Tenderfoot Demo, Groat, Herex, Gremlin Choker, Gremlin Cooler, Gremlin Jumper, Gremlin Knocker, Gremlin Lighter, Darkfang Mender, Ironclaw Mender, Tenderfoot Mender, Blazing Mortafire, Gremlin Mortafire, Icy Mortafire, Static Mortafire, Toxic Mortafire, Razwog, Darkfang Scorcher, Gremlin Incinerator, Grinchlin Scorcher, Ironclaw Scorcher, Tenderfoot Scorcher, Sputterspark, Ghostmane Stalker, Grinchlin Stalker, Darkfang Thwacker, Grinchlin Thwacker, Ironclaw Thwacker, Tenderfoot Thwacker, Void Thwacker, Warmaster Seerus |
| **Construct** | Battlepod, The Big Iron, Red Roarmulus Twins, Roarmulus Twins, Collector, Gold Puppy, Gun Puppy, Love Puppy, Plasma Dog, Red Rover, Rocket Puppy, Sick Puppy, Slush Puppy, Sparky, Electreant, Ironwood Sentinel, Lumber, Redward, Silversap, Vilewood, Void Lumber, Cryo Knight, Firo Knight, Mecha Knight, Poison Knight, Volt Knight, Hotrode, Isotrode, Retrode, Sleetrode, Voltrode, Brumabot, Cinderbot, Hazbot, Scuttlebot, Surgebot, Shufflebot, Tentacle, Tortodrone, Tortodrone (Corrupted) |
| **No Family** | Batterbot, Creep Cake, Mini Creep Cake, Current Cake, Dread Velvet, Apocrean Harvester, Fire Soul, Frozen Soul, Lost Soul, Poison Soul, Static Soul, Freed Soul, Void Soul, Sage Shankle, Golden Sage Shankle, Golden Sharp Shankle, Golden Dark Shankle, Golden Shankle, Sharp Shankle, Dark Shankle, Shankle, Swarm Seed, Swarm Turret, Wheel Launcher, Bog Wisp, Dream Wisp, Golden Bog Wisp, Golden Dream Wisp, Golden Storm Wisp, Golden Volcanic Wisp, Golden Winter Wisp, Storm Wisp, Volcanic Wisp, Winter Wisp |

## Notes

- **Bosses stay under their family**: Snarbolax and Rabid Snarbolax under Beast;
  Royal Jelly and Ice Queen under Slime; Roarmulus Twins and Red Roarmulus Twins
  under Construct; Lord Vanaduke and Darkfire Lord Vanaduke under Fiend; Margrel
  under Undead.
- **Variants are distinct entries**: elemental (Burning, Freezing, Choking,
  Surging), Overtimer, Alpha and Rabid, Golden, and Mk I–III prefixes/suffixes
  are separate client configs, so they are not merged.
- **No Family** contains event, drone and special enemies (cakes, souls,
  shankles, wisps, swarm pieces, wheel launcher) as well as the non-combat
  `Training Bag` entries (Beast, Construct, Fiend, Gremlin, None, Slime, Undead)
  and `Training Target`. The 34 count excludes those eight training/utility
  entries.
- **Name differences**: some config names differ from their displayed name, for
  example `Soldier of Almire` displays as **Almirian Crusader**, `Mimic` as
  **Treasure Mimic**, `Harvester` as **Apocrean Harvester**, `Gold Gun Puppy` as
  **Gold Puppy**, and `Perma Frostifur` as **Perma-Frostifur**. The corrupted
  Tortodrone config shares the display name **Tortodrone**.
- **Excluded**: abstract `(Base)` family entries. `actor.dat` also contains
  dev/unshipped monster configs with no shipped description or localized name
  (for example `Barlok`, `Dybbuk`, `Gold Trojan`, `Dreadnaught`); they are not
  part of this roster.

## Generated catalogue

`content/monsters/` holds the generated, read-only type catalogue:

- `catalog.json` — one entry per roster type, including unsupported ones.
- `catalog.sha256` — SHA-256 fingerprint of `catalog.json`; a mismatch is refused at startup.
- `overrides.yml` — the only hand-authored file: AI scheduling knobs, never stats.

Each type carries the native description config, display name, family, selected actor
config, an archetype default and, for supported types, the same prepared fields a placed
monster carries: the native stat block (`health` with the `health-scale` that produced it, or
the fixed pool a few configs author, `speed`, `targeted-speed`, `activate-time`, `react-time`,
`death-time`, `min-react-percent`, `turn-rate`, `show-health`, `defense.*`) and the attacks the
scene runtime already understands. A wave or GM spawn therefore arrives alive, with the health
and speed its own config authors, and starts in the native spawning activity. Unsupported types stay listed with their exact failing action
kinds; they cannot be spawned or referenced by a scene. The catalogue is parsed once at
startup and shared by every scene instance. `generatedFrom` records the SHA-256 of the
installed client's `actor.dat`, `description.dat` and `projectx-config.jar`.

Coverage of the 253 roster entries (Phase 0 gate: at least 60%):

| Family | Types | Supported | Unsupported |
|---|---:|---:|---:|
| Beast | 26 | 25 | 1 |
| Construct | 40 | 37 | 3 |
| Fiend | 29 | 29 | 0 |
| Gremlin | 33 | 33 | 0 |
| No Family | 34 | 31 | 3 |
| Slime | 45 | 33 | 12 |
| Undead | 46 | 34 | 12 |
| **Total** | **253** | **222 (87.7%)** | **31** |

Unsupported reasons are the client action kinds the fail-closed exporter still rejects:
`DungeonActionConfig$DamageTarget` (6), `$ImpulseTarget` (6),
`ProjectXActionConfig$StartConversation` (1), `ActionConfig$RotateActor` (1),
`ActionConfig$Switch` (1), `DungeonActionConfig$TableSpawn` (1),
`ConditionConfig$Action` chains (2), eight descriptions with no matching actor config, and
five whose verified relative-fire export changes shape. Treat this list as the remaining
exporter workstream, not as gameplay policy.

### Regenerating

The exporter is read-only against the installed client and refuses an existing output
directory, so review the output before copying it in:

```
java -cp dist/tortodrone.jar scripts/build/StockTools.java monster-roster "/path/to/Spiral Knights" /tmp/monster-roster
java -cp dist/tortodrone.jar scripts/build/StockTools.java monster-catalog "/path/to/Spiral Knights" /tmp/monster-catalog --catalog
```

Build the server JAR first (`./gradlew buildServer`). The report writes
`monster-roster.json` plus `monster-roster.txt` with per-family supported/unsupported counts
and every unsupported type. `monster-catalog` writes `catalog.json` and `catalog.sha256`.
After review, replace the two
files in `content/monsters/` and run `./gradlew validateContent` and
`./gradlew testUnit -PunitTests=MonsterCatalogTest`. Regenerating must produce byte-identical
output; sort-normalised object keys and descriptor field lists keep the file stable across
JVM runs.

### Overrides

Only these keys are accepted, per monster type id:

```yaml
monsters:
  darkfang_demo:
    activation-radius: 12
    leash-radius: 20
    think: alert
    archetype: bomber
```

- `activation-radius` 1–512, `leash-radius` 1–1024; leash may not be smaller than activation.
- `think` is `dormant`, `alert` or `engaged`; it sets the minimum band the monster may
  occupy (damage and proximity can still raise it). `archetype` is one of the six known
  scheduling policies; an unknown id fails startup.
- Unknown type ids, duplicate keys, unknown fields and identity/stat/timing fields fail
  startup rather than being ignored. All four keys reach type-backed placements; an explicit
  field on the placement still wins over the overlay.

The validator and scene loader understand a prepared `Monster` placement carrying
`monster-type: <id>`. Validation rejects an unknown or unsupported id, a non-monster
actor, or an actor config that differs from the catalogue type. At load time the reference
expands into the type's prepared attack graph and timing while the placement keeps its
native identity, geometry, health, speed and any explicit tuning field; the reference
itself is removed before the runtime sees the spec. The laboratory Companion Cube is
migrated this way (`actors.yml` alias `companion_cube_1_1`), preserving its committed
attack timings and `attack.0.blended: false` override. The exporter also surfaces
`monster-movement` and `attack.*.impulse-*` metadata that the older placement omitted.
`monster-movement` is read: a monster whose attack carries it keeps closing while the
sequence plays. `attack.*.blended` is read too (attack-time rotation), so the placement
keeps the committed value until a gameplay-reviewed change adopts the native one.

The three Crash Site `Monster`-kind placements are scripted tutorial Spiral Knights.
They have no `DescriptionConfig.Monster` roster entry, so they cannot become catalogue
types without inventing client data; they remain embedded prepared specs with their
scripted behaviour. No spawn command or new gameplay behaviour is provided by this
resolution step.

## Prepared actor sharing

`world/PreparedActor` parses a prepared spec once and caches the immutable result for
every identical `SceneContent.Spec`: movement script, script program, targeting, wander,
follow, attack motion, melee range caps, party platform, elevator, shutdown action and
scene-fire actions. `SceneEntities.Entity` keeps only per-instance mutable state (health,
activity, targets, paths, status and timers), so spawning many copies of one type does not
repeat graph parsing and cannot leak combat state between instances. The cache uses weak
keys, so it holds nothing after a scene's content is released.

## Activation and think ladder

Combat monsters are scheduled in three bands: `DORMANT`, `ALERT` and `ENGAGED`.
Dormant monsters remain in the scene and stay published to nearby clients, but skip
pursuit, pathing and attacks until an active player comes within their activation
radius. An alert monster reacquires a target on its policy cadence (250 ms for the
default melee policy); an engaged monster runs the full per-tick movement and attack
path. Dormant decisions use a stable id-staggered interval, while every tick still
performs one cheap distance check so a player who steps into range is noticed
immediately.

A prepared monster may set `activation-radius` (world units); otherwise the default
comes from its archetype (32 for melee). Damage is authoritative: any landed hit
forces `ENGAGED` for five seconds even without a nearby player. The radius is also the
acquisition distance, so a targeting monster that the ladder has woken acquires a knight
inside it; the native shape expansion alone covers only a couple of world units.
Party-follow behaviour is authored motion rather than combat pursuit and keeps its
previous every-tick integration; a monster that carries both native targeting and an idle
wander routine runs the ladder and wanders at the dormant cadence. Scripted tutorial
actors and an already-started attack sequence are never paused by the ladder.

Pursuit stops at the shortest reach any of the monster's weighted attack modes can use
from where it stands, not at the range of the mode drawn for this beat: a charge or long
shot no longer freezes a Retrode twelve units from the knight while it waits for its
cadence. The drawn mode's own range still decides whether it may fire.

At most 32 monsters are engaged at once. The cap is a server-side safety valve: already
engaged monsters keep running, damage still wakes its target, and a voluntary transition
waits in `ALERT` instead of starting pursuit.

## Archetypes

Every catalogue type carries one of six scheduling policies. An archetype contains only
activation radius, optional leash, think cadences and pursuit re-planning; it never
contains attacks, damage, speeds or timings. The exported native action graph remains the
sole source of behaviour.

| Policy | Activation | Leash | Dormant (ms) | Alert (ms) | Engaged (ms) | Repath (ms) |
|---|---:|---:|---|---:|---:|---:|
| `melee-chaser` (default) | 32 | none | 1000–1999 | 250 | 50 | none |
| `ranged-kiter` | 40 | none | 1200–2199 | 200 | 50 | none |
| `bomber` | 20 | 24 | 1200–2199 | 250 | 50 | 250 |
| `summoner` | 48 | none | 1400–2399 | 300 | 50 | 500 |
| `stationary` | 20 | none | 1000–1999 | 500 | 50 | none |
| `boss-scripted` | 64 | none | 1000–1999 | 100 | 25 | none |

The generated catalogue assigns policies deterministically from the exported action
graph, not from names or hand-authored stats: a type with no attacks is `stationary`; a
native actor spawn makes it a `summoner`; a bomb projectile makes it a `bomber`; any other
projectile makes it `ranged-kiter`; everything else is `melee-chaser`. Unknown policy ids
are rejected when the catalogue or overlay is parsed.

`boss-scripted` is applied only through `overrides.yml` and is capped at six types. The
shipped list is Darkfire Lord Vanaduke, Lord Vanaduke, Margrel, Roarmulus Twins, Royal
Jelly and Snarbolax; a seventh would refuse startup. `MonsterArchetypeTest` checks the six
policies, one wake/cadence check per policy, the generated assignment and the boss cap.

## Leash and despawn

A monster with `leash-radius` leaves combat once it is farther than that distance from
its placement anchor: it drops its target, walks back along a bounded path and regains
`leash-heal` health per second while returning. Damage overrides the leash for the
normal five-second damage grace, so a hit monster answers first. Leashing is opt-in:
an archetype may supply a default (only `bomber` currently does), and otherwise a scene
placement without the field keeps its previous pursuit range.

Waves and generation changes despawn without running death actions. The same cleanup
cancels the actor's queued source actions, clears status and paths, drops claims and
lifts, and removes the actor before the next publication, so no status pulse, action or
effect can resolve against it afterwards.

## Waves

Waves are scene runtime state, never catalogue data. `MonsterGroup` names a catalogue
type, one to sixteen anchors, `total`, `maxAlive`, an `intervalMs` between spawns, an
optional `respawnDelayMs`, an optional `onCleared` signal and the scene generation it
belongs to. `SceneEntities.addWave` validates the type and anchors before creating any
actor, so unknown or unsupported types refuse the whole group instead of half-spawning.

Runtime policy caps one scene at 64 live monsters, 32 engaged monsters and four wave
spawns per tick. A group never exceeds `maxAlive` even when `total` is larger, waits for
`respawnDelayMs` after a death, and latches `onCleared` once its total has spawned and
every actor is down. Each group carries the generation it was created for;
`SceneEntities.generation(next)` drops stale groups and their actors immediately. This
phase exposes the controller to scene code; it does not add a YAML wave format.

`MonsterWaveTest` covers concurrency, total, the spawn-rate cap, generation drop and
despawn cleanup. `MonsterLeashTest` covers disengagement, return-home, healing and the
damage override.

## Authoring encounters

A catalogue-backed placement adds `monster-type` to an existing actor alias; the native
binding supplies position, rotation and identity:

```yaml
actors:
  companion_cube_1_1:
    monster-type: companion_cube
```

Validation rejects an unknown or unsupported type, a non-monster actor and a config that does
not belong to the selected type. The type supplies the native attack graph, timing and default
archetype; the placement keeps its position, rotation and any explicit tuning field. Do not copy
attack graphs or stats into a map. Scripted tutorial actors are the only embedded exception and
cannot be promoted to catalogue types without new client data.

Runtime waves are code/controller state, not YAML. A `MonsterGroup` requires a catalogue type,
one to sixteen walkable anchors, `total`, `maxAlive`, a spawn interval, an optional respawn delay,
an optional cleared signal and the scene generation that owns it. `addWave` validates the type
and every anchor before creating an actor. Keep `maxAlive` at or below the scene cap of 64 and
expect at most 32 simultaneously engaged monsters and four wave spawns per tick.

Administrative spawns use the same catalogue path. `/spawn` and the stock F3 Actor Spawner accept
a type id, the native description config or a unique native actor config; a request is validated
as a whole, GM permission is rechecked and town scenes refuse spawning.

Before shipping an encounter, verify:

- every referenced type is supported in `content/monsters/catalog.json`;
- anchors are walkable and outside static collision;
- `maxAlive` is deliberate and total spawn volume is bounded;
- overrides contain scheduling keys only, and `boss-scripted` is limited to the six listed types;
- a focused test covers the new scene and the stock client loads it without a validation error.

## Observability

Each active scene keeps monotonic spawn/despawn and path counters plus a bounded 256-sample tick
window. `SceneSimulation.metrics()` and the admin API status route (`/admin/<secret>/api/status`) expose:

| Field | Meaning |
|---|---|
| `total` / `awake` / `engaged` | Current monster population by scheduling band |
| `byType` | Live population per catalogue type (`placed` for direct placements) |
| `spawned` / `despawned` | Lifetime counters, including wave and admin spawns |
| `pathSearches` / `pathQueued` / `pathDropped` | Admitted, waiting and overflowed A* requests |
| `pathFailures` | Admitted searches that returned no route |
| `tickP50Millis` / `tickP99Millis` | Recent simulation tick duration percentiles |

The WebUI overview shows one row per active scene and aggregate live/engaged counts; viewers can
read it without administrator rights. At debug level the server also logs one summary line per
scene every 30 seconds. The counters are observational only: they never change scheduling,
spawn or path decisions. `MonsterSoakTest` runs 64 monsters and eight observers for thirty
simulated minutes, then drains the generation and checks that caps, population groups and
spawn/despawn counters stayed consistent. The measured run completes in a few seconds on a
development machine; treat the printed ticks/second as a smoke signal, not a hardware benchmark.

## Administrative spawns

`/spawn` and the stock F3 **Actor Spawner** use the same catalogue-backed entry point as
waves. They accept a catalogue type id, its native description config or one of its native
actor configs; the server resolves the reference inside the generated catalogue, so no
arbitrary config, JSON or free-form field ever reaches an actor. Unsupported types are
refused with their failing action list, and the unmodified client normally sends the native
actor config name because it resolves `/spawn` names before the request leaves the client.

A request is validated as a whole before any actor is created: unknown types, blocked or
non-walkable positions, an out-of-range count or radius, and the 64-live-monster scene cap
all refuse without a partial batch. GM permission is rechecked from storage on each call,
independently of the client dashboard. `MonsterSpawnAdminTest` covers catalogue/native-name
resolution, all-or-nothing creation and the caps; `AdminServiceTest` covers dispatch,
authorization and the level-scene rule.

## Perception and path budget

A clear line of sight is reused for at most 150 ms, or until the target moves more than
0.5 world units or the monster is damaged. Only the monster's current position is cached;
candidate points sampled inside a path search always evaluate collision afresh.

A scene admits at most four A* searches per tick across combat pursuit, idle follow and
scripted movement, and those searches share a 12 ms wall-clock slice: the first is always
admitted and later ones wait when the slice is spent. A blocked search costs milliseconds,
so several actors reaching their repath deadline on the same tick would otherwise spend the
whole cadence in one tick. A denied request leaves the current path and `nextPath` deadline
in place, so the monster retries on a later tick and never searches more often than the
existing 50 ms floor. Deferred ids wait in a bounded 128-entry burst queue; overflow
drops and counts the oldest request instead of growing without limit.

## Spatial index

Perception and collision queries use a per-scene uniform grid with two-world-unit cells
instead of scanning every actor. Every live entity is bucketed under its conservative
extent (the farthest pawn-shape corner, pawn radius or bounds corner), so a lookup can
never miss a real contact. Moving actors are re-bucketed when they cross a cell, and
`statusPulse` widens its candidate box by the largest indexed extent. Candidates are
returned in entity insertion order, preserving the old linear-scan tie breaks.

The grid backs the four hot scans: sight blockers, `entitySegment` and `moveEntity`
obstacles, and status pulse targets. `SpatialIndexDifferentialTest` replays identically
seeded scenes through the indexed and linear paths on every bundled map and asserts
bit-identical actor state, path counters and a scripted status pulse. The linear scan
remains available behind a package-private constructor flag for that harness and for a
one-release rollback; production scenes always use the grid.

`MonsterPerfTest` measures the published budgets on the largest bundled map. A dormant
64-monster population costs about 0.05 ms per tick. A dense arena of 64 engaged monsters
with eight players stays near 5 ms p99, with no path search once the target is reachable.

## Source and derivation

- Family/enemy names come from the shipped `rsrc/config/description.dat`
  entries named `Monster/<Family>/...`; their `dname` message keys were resolved
  through `projectx-config.jar!/rsrc/i18n/monster.properties`.
- Matching actor configs exist under `Character/NPC/Monster/<Family>/...` in
  `rsrc/config/actor.dat`.
- The six-family model was verified with `javap` against
  `com.threerings.projectx.dungeon.data.Theme` in `projectx-pcode.jar`.
- Client files are not checked into this repository. This page records only the
  resulting names and family grouping.
