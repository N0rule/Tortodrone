# Map pipeline

Maps are **development inputs**, not runtime imports. A release build ships the compiled maps in
`content/maps`; the server never runs the compiler. Deployment maps are grouped by their
`type` (`town`, `training` or `level`), so a map's folder and its `map.yml` type must agree.

## Source layout

Only the guide and the template are tracked; per-map inputs are local client exports:

```text
map-sources/
  README.md              # tracked: export, author, compile and verify workflow
  map.example.yml        # tracked: the fields a source needs
  advanced_training/     # untracked: created on the author's machine
    scene.dat            # the only binary input
    map.yml              # identity and the facts a scene cannot state
```

```yaml
id: 294
name: Advanced Training Hall
type: training
zone-id: 1
zone-name: "%town:m.haven"
# spawn-x / spawn-y only when a town scene has several Destination portals
```

`zone-id` and `zone-name` are the two values a cached scene does not establish; read them from the
compiled map's `native/metadata.properties` when rebuilding a shipped map, whose
`native/scene.dat` is the scene to copy back here. Routing (`link`) is a
design decision and is not invented. Every compiled map records `scene-id`, `zone-id`,
`zone-name`, `version` and `sha256.scene.dat`, so a fresh export can be verified against it.

## Commands

```bash
./gradlew generateNativeCollision   # derive static collision + collision.bin from every map's scene.dat
./gradlew compileMapsFromSource -PgameDir=/path/to/read-only-game [-PreplaceMaps] [-Ponly=name]
./gradlew generateCollision         # recompute collision.bin from existing static-collision.properties
./gradlew validateContent
./gradlew build
```

`generateNativeCollision` discovers the Steam install through the same locator the WebUI artwork
step uses; `-PgameDir` overrides it. It never rewrites portals, actors or YAML — it only adds
collision to maps that already exist. Use it for the bundled maps; use `compileMapsFromSource`
for a new `.dat` source.

`compileMapsFromSource` invokes the stock exporter for each `map-sources/*/scene.dat`, installs the
map into the build deployment, and compiles `collision.bin`. `-PreplaceMaps` is for disposable
build output only; an existing deployment map is refused without it. `-Ponly=name` compiles one
source folder, which is how a new map is validated before the whole set is recompiled.

The stock exporter chooses a scene's default arrival from the authored markers, in this order:
`Dynamic/Portal/Level Start`, then `Dynamic/Elevator/Start Platform` (party lobbies), then
`Dynamic/Portal/Destination` (towns, selected by an explicit `spawn-x`/`spawn-y` when several
destinations exist). A scene with none of these cannot be imported without an authored spawn, and
the importer refuses it instead of inventing a coordinate.

Scene death spawns become bounded actor templates only when every lifecycle action in the
template is executable. An unsupported leaf (for example the Crash Site knight-part debris) is
reported in `native/import-report.txt` and left as an unsupported action; it does not fail the
scene import and it does not silently change the authored graph.

Rescue Camp's Greta 2 conversation needed one dialogue exception: the packed client wraps the
archived authored `SetObjective` in its class-default empty `Tagged("")`/`Source` condition, while
the captured `conversation.xml` carries the unguarded `SetMemory` + `SetObjective` compound. The
exporter removes that placeholder only for the allowlisted `default-tagged-guard` footprint and
only when the remaining graph exactly equals the captured authored action. Real guards, changed
objectives and unfootprinted responses are refused. `compileMapsFromSource -Ponly=rescue_camp`
therefore regenerates the shipped pack, and `camp-story-check` exercises the resulting Greta
memory and objective at runtime.

## Generated artifacts

```text
content/maps/<type>/<name>/
  map.yml
  portals.yml
  actors.yml
  native/
    scene.dat
    collision.bin
    bindings.json
    metadata.properties
```

`collision.bin` is versioned, gzip-compressed, and pinned to `sha256(scene.dat)` by its header and
by `metadata.properties`. It contains:

- exact 1-unit tile masks and floor cells,
- native placeable shapes (circle, capsule, polygon, rail) with masks, source entry ids and
  stable ids,
- map bounds.

The runtime builds a uniform-grid broadphase from those shapes. A movement query touches only the
shapes near the body; it does not scan the map. Portal entrances are validated against the same
exact collision, and projectile/entity queries use the same broadphase rather than scanning every
shape. `walkability.gz` and `static-collision.properties` are not generated or read by the
unified pipeline; `collision.bin` is the only collision artifact.

## Guarantees

- The compiler refuses a scene whose spawn is not on a supported floor or is blocked.
- Collision is tied to the scene hash; a changed `.dat` cannot silently reuse old collision.
- `validateContent` fails if a map carries native static collision without a generated
  `collision.bin`.
- No map behaviour is invented: unsupported actors, actions and portal geometry are reported by
  the exporter and remain absent.
- Every exported placeable shape carries its source entry id. When a door opens or a block is
  destroyed, the movement query ignores that source's static shape and the entity's dynamic
  penetration takes over.

## Current status

All nineteen bundled maps now carry generated exact collision:

| Maps | Exact collision |
| --- | --- |
| haven, bazaar, arcade, garrison, rescue_camp, rescue_camp_state_2, advanced_training, crash_site, laboratory, hall_of_heroes, mission_lobby, ancient_generator, ironclaw_assembly, ironclaw_workshop, terminal_1, jigsaw_valley_the_jade_tangle, shadow_wildwoods_path, shadow_wildwoods_ruins, shadow_wildwoods_snarbolax | generated and used |

`mission_lobby` is the stock mission ready room (scene 351, `%dungeon:m.mission_lobby`).
`levels.sql` row 114 names it as the `mission_lobby` scene, so its zone is
`ZoneUtil.qualifyZoneId(2, 114)`. It has no hostile placements and no portal of its
own; a playable route enters it through the authored party scene handshake described
in [Missions](content.md#missions), and `/sgo 351` remains available for inspection.

The level maps are imported only when a mission route needs them. `ancient_generator`
is the pinned opening floor. `ironclaw_assembly`/`ironclaw_workshop` and the three
`shadow_wildwoods_*` floors are stock scenes imported for imported rank missions;
`ironclaw_twins` (scene 322) is not bundled because its native WarpActor action is
not implemented. A bundled floor is not by itself proof that a mission route is
playable.

`terminal_1` (scene 327) and `jigsaw_valley_the_jade_tangle` (scene 376) are the
first floors imported for coverage rather than for a route: no bundled route places
either, so both are pinned at depth 0 and the second one's monster tables resolve
their depth-zero band. Their zone pairs are derived, not typed — the scene's own
name key for `zone-name`, and `ZoneUtil.qualifyZoneId(2, levelId)` for the reference
level row that serves the scene for `zone-id`; the reasoning and the two bundled
values that do not follow it are recorded in the roadmap's Phase 9 notes.

`collision.bin` is 479 KiB for all nineteen maps in total. `walkability.gz` is no longer required or generated: `collision.bin` is mandatory, and the runtime
collision view is exact for movement, portal entrances, entities and projectile sweeps. A
generated town map validates against the full deployment; portals whose destination scene is
absent are dropped and reported rather than published as dead travel edges.

## Scaling to 500+ maps

- One compact binary per map; no per-map bitmap is required at runtime.
- Collision is loaded per map and indexed once; queries are grid-local.
- `scene.dat` and `collision.bin` are hash-checked and immutable after compilation.
- A `SceneCatalog` indexes all map ids from metadata and loads a map body on first use. Only the
  entry scene (plus the tutorial/opening maps the registry explicitly asks for) is loaded at
  startup; `validateContent` still forces every map and validates the full portal graph.
- The compiler is fail-closed, so a large batch either publishes a consistent map or refuses it
  before the release is assembled.
