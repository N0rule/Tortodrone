# Map pipeline

Maps are **development inputs**, not runtime imports. Releases ship precompiled maps in `content/maps/<type>/<name>/` (`type` is `town`, `training`, or `level` and must match `map.yml`); the server never runs the map compiler.

## Source layout

Only the guide and template are tracked under `map-sources/`; per-map inputs live locally during authoring:

```text
map-sources/
  README.md              # tracked workflow guide
  map.example.yml        # tracked template
  <map_name>/            # untracked local source
    scene.dat            # binary scene export
    map.yml              # identity + zone metadata
```

```yaml
id: 294
name: Advanced Training Hall
type: training
zone-id: 1
zone-name: "%town:m.haven"
# spawn-x / spawn-y only when a town scene has multiple Destination portals
```

`zone-id` and `zone-name` cannot be derived from `scene.dat` alone (for rebuilds, read them from `native/metadata.properties` beside `native/scene.dat`). Portal routing (`link`) is authored explicitly. Every compiled map records `scene-id`, `zone-id`, `zone-name`, `version`, and `sha256.scene.dat`.

## Commands

```sh
./gradlew generateNativeCollision      # rebuild collision.bin from every bundled map's scene.dat
./gradlew compileMapsFromSource -PgameDir=/path/to/read-only-game [-PreplaceMaps] [-Ponly=name]
./gradlew generateCollision            # recompute collision.bin from static collision data
./gradlew validateContent
./gradlew build
```

- `generateNativeCollision` locates the Steam client automatically (`-PgameDir` overrides) and updates collision on existing maps without altering portals, actors, or YAML.
- `compileMapsFromSource` exports `map-sources/*/scene.dat` into the build deployment and compiles `collision.bin`. Existing deployment maps are refused unless `-PreplaceMaps` is passed (disposable output only); `-Ponly=name` compiles a single folder.
- **Default arrival selection:** `Dynamic/Portal/Level Start` → `Dynamic/Elevator/Start Platform` → `Dynamic/Portal/Destination` (disambiguated by `spawn-x`/`spawn-y` when multiple exist). Scenes without an authored marker are refused.
- **Death spawns:** exported as bounded actor templates only when every lifecycle action is executable; unsupported leaves (e.g. Crash Site knight-part debris) are logged to `native/import-report.txt` and omitted without inventing behavior.
- **Rescue Camp Greta 2 exception:** the packed client wraps the authored `SetObjective` in a class-default empty `Tagged("")`/`Source` guard; the exporter strips that placeholder only for the allowlisted `default-tagged-guard` footprint when the remaining graph matches the captured `conversation.xml` exactly. `camp-story-check` verifies the resulting memory and objective at runtime.

## Generated artifacts and guarantees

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

`collision.bin` is versioned, gzip-compressed, and hash-pinned to `sha256(scene.dat)` (in both its header and `metadata.properties`). It stores 1-unit tile masks/floor cells, native placeable shapes (circle, capsule, polygon, rail) with source entry IDs, and map bounds. It is the sole collision artifact (`walkability.gz` and `static-collision.properties` are not used).

**Guarantees:**
- Spawns off supported floor or inside collision are refused at compile time.
- A changed `scene.dat` cannot reuse stale collision; `validateContent` requires `collision.bin`.
- Runtime queries use a uniform-grid broadphase for movement, portals, entities, and projectile sweeps; opening doors or destroying blocks disables their matching source-entry static shapes dynamically.
- Unsupported actors, actions, and portals are reported rather than invented; town portals whose destination scene is absent are dropped and reported.

## Bundled maps (19)

All 19 bundled maps ship with generated exact collision (`collision.bin` totals ~479 KiB):

| Type | Maps |
| --- | --- |
| **town (6)** | `haven`, `bazaar`, `arcade`, `garrison`, `rescue_camp`, `rescue_camp_state_2` |
| **training (1)** | `advanced_training` |
| **level (12)** | `crash_site`, `laboratory`, `hall_of_heroes`, `mission_lobby`, `ancient_generator`, `ironclaw_assembly`, `ironclaw_workshop`, `terminal_1`, `jigsaw_valley_the_jade_tangle`, `shadow_wildwoods_path`, `shadow_wildwoods_ruins`, `shadow_wildwoods_snarbolax` |

- `mission_lobby` (scene 351, `%dungeon:m.mission_lobby`, `ZoneUtil.qualifyZoneId(2, 114)`) is the stock mission ready room entered via the party scene handshake ([Missions](content.md#missions); `/sgo 351` works for inspection).
- Level maps are imported as routes or coverage need them (`ancient_generator` is the opening floor; `ironclaw_twins` scene 322 is excluded because `WarpActor` is not yet implemented). A bundled floor alone does not imply a playable mission route.
- `terminal_1` (scene 327) and `jigsaw_valley_the_jade_tangle` (scene 376) are coverage floors pinned at depth 0, with derived `zone-name` and `ZoneUtil.qualifyZoneId(2, levelId)` (see [Phase 9 notes](bugfix-roadmap.md#phase-9-notes)).

## Scaling to 500+ maps

- Compact per-map `collision.bin` (no per-map runtime bitmaps), indexed once into a grid-local broadphase.
- `SceneCatalog` indexes all map IDs from metadata and lazy-loads map bodies on first use (loading only startup/opening maps at boot; `validateContent` still checks every map and the full portal graph).
- Fail-closed compilation prevents half-published batches from entering a release.
