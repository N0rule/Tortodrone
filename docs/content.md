# Editing server content

Tortodrone uses one `content/` tree and YAML under `config/`. Edit a file, validate it, and restart the server — no pack selection, manual hashes, Java compilation, or hot reload. Player accounts, inventories, and progression live in PostgreSQL. Back up a stopped deployment before upgrading.

```text
config/
  server.yml                 listener, limits, party cap, logs, startup-map
content/
  maps/<type>/<map>/         type is town, training, or level (must match map.yml)
    map.yml                  identity, default entrance, instance count
    portals.yml              arrivals and travel destinations
    actors.yml               placed actor overrides
    mechanics.yml            map-local numeric rules and signals
    npcs/<npc>.yml           dialogue graphs and text
    native/                  pinned scene, collision.bin, bindings, metadata
  items/                     weapons.yml, gear.yml, costumes.yml, accessories.yml,
                             materials.yml, consumables.yml, misc.yml
  town/                      shops.yml, recipes.yml, stations.yml, sprites.yml,
                             variants.yml, accessories.yml, progression.yml
  monsters/                  generated catalog.json, catalog.sha256, overrides.yml
  loot/boxes/                readable Lockbox and Prize Box definitions
  missions/                  per-mission folders (mission.yml, grants.yml, comlink.yml, route.yml)
  systems/                   achievements + reserved post-0.42.0 system folders
  shared/                    trap-cycles.yml, statuses.yml, combat.yml, mechanics.yml,
                             dialogues.yml, presentation.yml, destinations.yml,
                             loot/{groups,boxes}.yml, missions/, news/news.yml
  _internal/                 item bindings/arguments, Town defaults, fire graphs, mission recipe pools, provenance
plugins/README.md            reservation only (no plugin loader)
data/                        private runtime state, keys, and logs (never in Git)
```

`./gradlew build` prepares `dist/{content,config,plugins,webui}` beside `dist/tortodrone.jar` completely offline once Gradle dependencies are cached.

**Bundled totals:** **24 maps** (6 town: `haven` 1, `bazaar` 2, `arcade` 3, `garrison` 445, `rescue_camp` 217, `rescue_camp_state_2` 218; 1 training: `advanced_training` 294; 2 test: `combat_lab` 1500, `pvp_arena` 1501; 15 level: `crash_site` 398, `laboratory` 30893, `advanced_training_mission` 28906, `final_test` 314, `hall_of_heroes` 318, `mission_lobby` 351, `ancient_generator` 337, `ironclaw_assembly` 320, `ironclaw_workshop` 324, `terminal_1` 327, `jigsaw_valley_the_jade_tangle` 376, `shadow_wildwoods_path` 380, `shadow_wildwoods_ruins` 382, `shadow_wildwoods_snarbolax` 384, `sanctuary` 357), **9,687** indexed item definitions (**394** weapons, **146** shields), **253** monster descriptions (**222** supported), **273** missions, and **254** boxes (**247** enabled). Indexed definitions do not imply full gameplay support; see [Architecture](architecture.md) and the [stock support index](data/item-support.csv).

## Configuration and validation

`config/server.yml` holds server policy and the PostgreSQL target only (static merchants live in `content/town/`; Depot and Auctions live in PostgreSQL):

```yaml
server-ip: 0.0.0.0
server-port: 47624
webui/content_url-port: 8080
max-clients: 16
party-max-players: 4
scene-tick-millis: 50
scene-max-active: 256
scene-max-shot-actors: 512
scene-max-alive-monsters: 64
scene-max-engaged-monsters: 32
party-reconnect-grace-seconds: 120
log-mode: normal
log-max-mib: 10
log-retention: 5
startup-map: haven
```

- `startup-map` must name an installed town map. New knights start in Crash Site; completed knights enter the native Ready Room ([README](../README.md#step-5-connect-the-game-client)). `--config path.yml` selects an alternate config without moving `data/`.
- `party-max-players` (`1–64`, default `4`) sets server-supplied `LevelPartyObject.memberLimit` and is enforced by `PartyRegistry` (excess invites fail with `"The party is full"`). The stock client renders every member row it receives (rows past ~13 clip off the bottom of a default window without error). Haven publishes a town party object so the client offers party invite controls.
- **Invitations follow the native `PartyObject.cj` rule:** an open party lets any member invite, and a locked (invite-only) party lets only the leader. Accepting an invitation from Haven follows the party into its current instance with the same forced travel a friend join uses; a failed destination rolls the new seat back. Invites sent from inside a mission are refused because the native `restricted` flag hides the control there.
- **Party split is refused:** the stock go-ahead dialog appears only where the server sets `Status.flags` bit 16, and the join card only from a server-published `splitInvites` entry; both belong to a dungeon party intersection that no imported route carries. The stock `/split` and `/advance` chat commands still call the level party service, so those methods answer the stock `m.internal_error` confirm instead of leaving the client callback pending. The join-split method and the social-feed party join stay unreachable because no split invite or feed entry is ever published.
- Scene and party limits are deployment policy: `scene-tick-millis`, `scene-max-active`, `scene-max-shot-actors`, `scene-max-alive-monsters`, `scene-max-engaged-monsters`, and `party-reconnect-grace-seconds` tune simulation bounds without code changes.
- The knight dodge cooldown (`8000` ms in `WeaponCatalog`) is a verified stock value, not a deployment setting.

Validate content offline without starting listeners or opening the database/keys:

```sh
java -cp dist/tortodrone.jar org.tortodrone.resources.ContentManager /deployment
```

YAML parsing is data-only with bounded sizes/depth, duplicate-key rejection, symlink rejection, and strict field/reference/fingerprint checks. Startup validates and publishes one immutable snapshot; gameplay performs no YAML parsing or filesystem scans.

## Uplink News

`content/shared/news/news.yml` defines one or more banner packs; each login picks one at random and the client fetches images from `content_url + news/<file>` over the shared `webui/content_url-port` (legacy `news-port` is accepted if consistent):

```yaml
enabled: true
packs:
  - featured:
      image: featured.png
      tooltip: Tortodrone Server
      url: https://github.com/N0rule/Tortodrone
```

- `featured` (570×300 PNG/JPEG) is the pack's only banner and is required; a pack is a single banner because the stock News panel draws one 570×300 promo slot. Startup checks image headers and enforces an 8 MiB file cap without initializing AWT; paths may not escape `content/shared/news/`. No banner assets are bundled.
- `tooltip` appears only when `url` or `action: depot` (opens native Supply Depot) is set; other actions are rejected.
- An absent `news.yml` or `enabled: false` returns no News; `enabled: true` with no packs fails startup.
- Symptom: the News tab shows the client's red error icon and `projectx.log` reports `Could not read news image ... <status>`. The client concatenates its launcher **Content URL** with the value, so a stock `http://content.spiralknights.com/` there means our banner is requested from the stock CDN. Set the Content URL to `http://<server host>:<webui/content_url-port>/` — the trailing slash is required — and relaunch, since the launcher rewrites `code/config.jar`'s deployment properties only at launch.

## NPC dialogue

Dialogue files live at `content/maps/<type>/<map>/npcs/<npc>.yml` (example: `content/maps/training/advanced_training/npcs/konway.yml`):

```yaml
id: konway
dialogue:
  initial: part 1a
  nodes:
    part 1a:
      text: "Welcome to our advanced training hall. Here you will find useful survival tips to help you on your journey through the Clockworks. \n\nWould you like some directions?"
      responses:
      - text: Sure, where should I start?
        next: part 2a
      - text: No thanks, I'll explore the place myself.
        close: true
```

- Node keys, `next`, response order, `close: true`, and `action: <index>` (verified native station/command actions) must match native bindings in `native/bindings.json`.
- **Shared dialogues:** identical dialogues across maps can live in `content/shared/dialogues.yml` and be referenced as `dialogue: {shared: <name>}` (never mixed with local `initial`/`nodes`).
- **Stock client text constraint:** the unmodified Conversation window passes both messages and responses through `MessageBundle.get(key, knightName)`, bypassing the `~` literal decoder. Unchanged text keeps its native localization key; edited text is accepted only when it matches another verified source string in the same NPC's native bindings. Arbitrary new sentences are rejected because the unmodified client would render a missing-translation fallback with the knight name appended.

## Items and weapon controls

Item YAML files under `content/items/` map stable administrator IDs to `name`, `category`, optional `subcategory`, flags, and combat/shield controls. Editing `name` affects admin discovery only — the unmodified client localizes items from its own config. Abstract authoring entries (`Base` / `/Parts/`) use category `Internal` / `Base`.

- **Authoritative bindings:** `_internal/item-bindings.json` maps each stable ID to its native config path, stock ID, native type, slot, localization key, serialization variant, optional seed, and equipment membership; `_internal/item-arguments.json` stores typed model arguments. Never renumber or rename existing IDs (saved inventories and Depot offers store native paths). Six dev entries lacking stock localization keys use `~` literal server labels.
- **Model arguments:** an entry's arguments are a stock config graph, not only one model reference: nested data objects, lists, collections, maps, enums, nulls, floats and longs keep their native classes and field order so the server can stream them again. Bindings with an empty argument map rely on the client resolving that item from its stock ID instead. Compound-model costumes (for example the four Dev costumes) need this graph plus an `ARMOR_COSTUME` slot to become grantable.
- **Stable ID rule:** generated once from the last segment of the native path (NFKD ASCII lowercase `_`-joined, max 110 chars; colliding stems append `_s<stock-id>_<12-hex-sha256>`). Once assigned, bindings are authoritative.
- **References:** use readable IDs (e.g. `wrench_wand`), exact native paths, or legacy `sw:wrench-wand` aliases in shops, recipes, tokens, sprite food, progression, overrides, blockers, and `shared/combat.yml`.

Complete shipped weapon example (`content/items/weapons.yml`):

```yaml
items:
  wrench_wand:
    name: Wrench Wand
    category: Sword
    rarity: 2
    bindsWhenEquipped: true
    combat:
      movement:
        whileAttacking: 1
        whileCharging: 1
      combo:
        maximumAttacks: 3
        repeatSequence: true
        attacks:
          first_swing:
            step: 1
            timing:
              effectStartsAfterMs: 200
              nextAttackAfterMs: 433
              actionEndsAfterMs: 766
          second_swing:
            step: 2
            timing:
              effectStartsAfterMs: 200
              nextAttackAfterMs: 433
              actionEndsAfterMs: 766
            movement:
              startsAfterMs: 100
              durationMs: 150
              forwardImpulse: 1.25
          third_swing:
            step: 3
            timing:
              effectStartsAfterMs: 200
              nextAttackAfterMs: 877
              actionEndsAfterMs: 877
            movement:
              startsAfterMs: 100
              durationMs: 150
              forwardImpulse: 2
      charge:
        fullChargeAfterMs: 3000
        fullChargeAction:
          timing:
            effectStartsAfterMs: 526
            nextAttackAfterMs: 1442
            actionEndsAfterMs: 1442
          movement:
            startsAfterMs: 500
            durationMs: 200
            forwardImpulse: 1
        incompleteChargeAction:
          timing:
            effectStartsAfterMs: 175
            nextAttackAfterMs: 408
            actionEndsAfterMs: 741
          movement:
            startsAfterMs: 0
            durationMs: 175
            forwardImpulse: 1
```

### Attack and shield semantics

- **Sequences:** swords use `combo`, guns use `firingSequence`, bombs use `deploymentSequence`. `step` is contiguous starting at 1; `maximumAttacks` limits chains (0 = unlimited); `repeatSequence` wraps instead of repeating the last stage. Optional `recoveryAction` runs at rearm after reaching the chain limit.
- **Charging:** releasing at or after `fullChargeAfterMs` triggers `fullChargeAction`. Early release uses the next normal sequence stage when normal stages exist; `incompleteChargeAction` runs on early release only for weapons with no normal attacks (e.g. charge-only bombs).
- **Speed & movement:** attack-speed modifiers divide effect/rearm/clear times and impulse start delay (integer truncation), never impulse duration or translation. Both weapon and stage `allowMovementInput` must be true to move during a stage. Impulses rotate with facing and integrate `2t - t²` displacement over `durationMs`.
- **Shields:** group `health`, `regeneration.{fullHealthAfterMs, delayAfterHitMs, delayAfterBreakMs}`, `defendingSpeedAdjustment` (additive; e.g. `-0.5` → 0.5× multiplier, also inherited by omitted per-class `defendingSpeed` modifiers), and `bash.{healthCostFraction, action}` (requires full shield health). Modifier classes are `NONE`, `SWORD`, `HANDGUN`, `BOMB`.

### Scalar field reference (`ItemFields`)

Generated and validated by `java -cp tortodrone.jar org.tortodrone.resources.ItemFields`:

| Field | Meaning | Unit | Omitted default | Range | Applies to |
| --- | --- | --- | --- | --- | --- |
| `name` | Admin display label (does not change client localization) | characters | required | 1.0…512.0 | all items |
| `category` | Admin category (independent of native class/slot) | characters | required | 1.0…512.0 | all items |
| `subcategory` | Optional admin grouping (e.g. Aura) | characters | absent | 1.0…512.0 | all items |
| `rarity` | Native star rarity (`-1` unranked) | stars | -1 | -1.0…10.0 | all items |
| `bindsWhenEquipped` | Bind on equip | boolean | false | 0.0…1.0 | all items |
| `stackable` | Existing stack handling | boolean | false | 0.0…1.0 | all items |
| `permanent` | Permanent items must remain locked | boolean | false | 0.0…1.0 | all items |
| `locked` | Existing locked-item restriction | boolean | false | 0.0…1.0 | all items |
| `legacy` | Reference-only marker: pinned for tooling/digests, never granted/equipped/listed | flag | absent | `reference-only` | all items |
| `effectStartsAfterMs` | Effect activation offset (fire graph delays are additional) | ms | 0 | 0.0…600000.0 | combat / shield action |
| `nextAttackAfterMs` | Earliest rearm threshold | ms | 0 | 0.0…600000.0 | combat / shield action |
| `actionEndsAfterMs` | Attack state clear offset if uninterrupted | ms | 0 | 0.0…600000.0 | combat / shield action |
| `fullChargeAfterMs` | Charge duration before equipment charge modifiers | ms | 0 | 0.0…600000.0 | combat / shield action |
| `resetAfterEffectMs` | Chain reset after effect activation (0 = action end; cooldown uses effect time) | ms | 0 | 0.0…600000.0 | combat / shield action |
| `startsAfterMs` | Movement impulse start offset (scaled by attack speed) | ms | 0 | 0.0…600000.0 | combat / shield action |
| `durationMs` | Movement impulse duration (not scaled by attack speed) | ms | 0 | 0.0…600000.0 | combat / shield action |
| `delayAfterHitMs` | Shield regen delay after surviving hit or bash | ms | 0 | 0.0…600000.0 | combat / shield action |
| `delayAfterBreakMs` | Shield regen delay after break | ms | 7000 | 0.0…600000.0 | shield.regeneration |
| `fullHealthAfterMs` | Time to regenerate full shield health after delay | ms | 1 | 1.0…600000.0 | shield.regeneration |
| `maximumAttacks` | Chain limit (0 = unlimited) | count | 0 | 0.0…32.0 | combat sequence |
| `step` | Explicit contiguous stage position starting at 1 | position | 1 | 1.0…32.0 | sequence attacks |
| `repeatSequence` | Wrap normal stage selection instead of repeating final stage | boolean | false | 0.0…1.0 | combat sequence |
| `allowMovementInput` | Weapon AND active stage must allow movement input | boolean | false | 0.0…1.0 | combat.movement / attack.movement |
| `whileAttacking` | Base movement multiplier while attacking | multiplier | 0.0 | 0.0…100.0 | combat.movement |
| `whileCharging` | Base movement multiplier while charging | multiplier | 0.0 | 0.0…100.0 | combat.movement |
| `forwardImpulse` | Facing-relative impulse translation (`2t - t²`) | game units | 0.0 | -10000.0…10000.0 | attack.movement |
| `sidewaysImpulse` | Perpendicular impulse translation (`2t - t²`) | game units | 0.0 | -10000.0…10000.0 | attack.movement |
| `health` | Shield health pool | health | 0 | 0.0…100000.0 | shield |
| `defendingSpeedAdjustment` | Base shield speed adjustment (`-0.5` = 0.5×); supplies omitted `defendingSpeed` | fraction | 0.0 | -1.0…0.0 | shield |
| `healthCostFraction` | Fraction of max shield spent on bash (full shield required) | fraction | 0.0 | 0.0…1.0 | shield.bash |
| `chargeTime` | Positive reduces charge time: `base × (1 − sum)` capped to `±0.48` | fraction | 0.0 | -1000.0…1000.0 | modifiers per weapon class |
| `speed` | Movement multiplier `1 + sum` capped to `±0.24` | fraction | 0.0 | -1000.0…1000.0 | modifiers per weapon class |
| `attackSpeed` | Timing divisor `1 + sum` capped to `±0.24`, then status scaling | fraction | 0.0 | -1000.0…1000.0 | modifiers per weapon class |
| `defendingSpeed` | Defending multiplier `1 + equipped gear sum` (weapon excluded) | fraction | shield adjustment or 0 | -1000.0…1000.0 | modifiers per weapon class |

### Fire graphs, status damage, and legacy items

- **Fire graphs:** weapon damage, damage types, statuses, and projectiles live in `_internal/fires.json.gz` (pet graphs in `_internal/pet-fires.json.gz`). Regenerate plain JSON with `StockTools fires` and compact with:
  ```sh
  java -cp dist/tortodrone.jar scripts/build/StockTools.java fire-compact plain.json content/_internal/fires.json.gz
  ```
- **Enemy statuses:** item status effects apply to scene enemies (including status-only hits and the 33 chemical bomb blast + cloud areas from `actor.xml`). Stun scales attack timing by captured speed, freeze blocks turning, poison suppresses regen (`EnemyItemStatusTest`, `SceneStatusTest`). Unrecovered server-only fixed areas (some ghost-sword/shard opening blasts) are never guessed.
- **Reference-only legacy items (56 records):** client build `20261218170451` resolves all live catalog items, while 56 pinned older records (5 server-only weapons — `Fiery Diskgun`, `Static Diskgun`, `Celestial Orbitgun (OLD)`, `Overcharged Mixmaster (OLD)`, `Amputator (Calibur)` — plus 51 superseded `(Dev)`/`Test`/retired paths listed in `content/_internal/provenance/legacy-items.txt` and `docs/data/orphaned-items.json`) carry `legacy: reference-only`. They stay pinned for digests/migration history, are hidden from WebUI/console listings (`items info <config>` still resolves them), and are refused by `ItemCatalog.require` on all grant/equip paths. Every weapon fires only its own authored fire graph (`LegacyItemPolicyTest`).
- **Offline item migration (older path-keyed YAML):**
  ```sh
  java -cp /new/tortodrone.jar org.tortodrone.resources.ItemMigration /old/deployment /fresh/item-candidate
  ```
  Validates and converts into a fresh candidate without touching PostgreSQL or keys (legacy pack deployments use `ContentMigration`).

## Missions

`content/missions/` stores one folder per mission (`mission.yml` required; `grants.yml`, `comlink.yml`, `route.yml` optional), with shared groups and prestige/crown properties in `content/shared/missions/` and shared generic/rotating gate summaries in `content/shared/gates.yml`. Flat `.yml` files directly under `content/missions/` are refused.

- **Checked-in import:** **273 missions** (108 rank, 147 prestige, 3 expansion, 15 hidden), 1 group, 27 properties, **35** rank comlink graphs, **167** mission gate routes, and **23** shared gate summaries (16 generic and 7 rotating). The tutorial gate (`397`) is fixed wire data; the pinned opening gate (`398`) is advertised once; every other imported mission and shared gate summary is advertised in gate-id order, four routes are playable alongside the pinned opening gate, and locked or unsupported Starts confirm silently without chat text. Captured wheel starts are normalized to `1798416000000`, redacted tokens stay `0`, wedge colorizations and custom HSV offsets are preserved, and player-owned generic gates are excluded.
- **NPC rank conversations:** five rank missions (`reporting_duty`, `minerals_rock`, `alchemy_beginners`, `alchemy_mastery`, `advanced_alchemy`) reference an empty or town-launching stock "A" conversation, so stock starts them by walking to the NPC. Tortodrone opens the matching "B" dialogue from the mission card instead. Their graphs are pinned by `import_pinned_mission_comlinks.py` because the current client build drops response jumps; Reporting for Duty's closing `SetObjective`/`SetMemory` story actions are skipped (no server system reads those names).
- **Card dialogue coverage:** the pinning importer also rebuilds the armorsmith card chain for `shopping_again`, whose stock "A" conversation is served directly from the card. `MissionCoverageTest` pins the counts (96 drawn cards, 35 comlinks, 167 mission gates, 23 shared gates) and proves that every drawn conversation card has a graph except the scene-bound `securing_camp`, that `choose_your_sprite` is the only drawn `gate_conversation` card without one (the Spiral Laboratory gate names no conversation, so its archived Laboratory Visit B graph is served on arrival), that every graph has one reachable close, that every drawn reward card has concrete grants, that every drawn prestige band resolves, and that every drawn gate card carries an imported route summary. Rotating and prestige mission summaries (`beyond_axes_of_evil`, `return_of_ur`, `rotting_metropolis`, `p_halloween_r*`) preserve their official wheels, wedges, colors and prestige ids but refuse play while their map scenes or settlement support stay unbundled.
- **Missions HUD & Rhendon:** the Activities `Missions` panel requires `progressFlags` bit 16 or `securing_camp` completion; Tortodrone sets bit 16 for knights past the intro (`openingStage` 3 or grandfathered `-1`). Rank 1.1 (`securing_camp`) starts by forcing travel to Rescue Camp 217 where Rhendon is talked to in the scene; Rank 1.3 (`first_contact_b`) forces travel to Camp 218 and opens its arrival comlink, including when that comlink was already delivered. Locked or unavailable mission cards confirm silently with no chat text, matching the client's own locked-card and disabled-Start presentation. The stock Watch tab requests operation campaigns (method 8) for gates Tortodrone does not host, so it shows the client's own empty-campaign notice while the Rank tab starts and opens missions normally.
- **Rank settlement & exchanges:** first completions pay catalogue grants/prestige, promote rank via stock rules, and publish settlement/item deltas. A completed card replays only when the stock `MissionConfig.Rank` rule allows it (repeatable, deployed, gate/conversation-backed, and Haven access for the crash-site chain): the replay refreshes its receipt as an update, opens the completion dialog with no rewards and 0 prestige, and does not count toward rank again. The opening-stage checkpoint pins only a first attempt; a completed card follows the stock replay rule alone, so the server accepts the earlier opening conversation wherever the card is reachable. Repeat gate runs record higher difficulty bands. Conversation missions settle on their closing comlink response; the 9 rank exchanges consume ingredients via mission-service method 1 and never replay.
- **Prestige daily exchanges:** all 32 choose-exchange cards resolve their ingredient pools from `_internal/mission-recipes.json`, the ordered native candidates exported by `scripts/compat/MissionRecipeExport.java`. The server rebuilds each knight's daily row with the client's own seed (`PST8PDT` midnight ^ the knight's wire id, its global world id ^ mission id) and consumes whole stacks only up to the demanded count, so split stacks keep their remainder. Rank ranges and `FixedDayInterval` schedules gate the card exactly like the client; a completed daily card resets after PST midnight and pays the mission's own property band each time. Prestige gate/expansion mission completion and gate-conversation lobbies remain unimplemented.
- **Party mission starts:** the board's four stock buttons send the client's own flags: solo is `(true, false, false)`, private is `(true, true, true)` and create is `(false, false, false)` (the third flag is the private-instance bit; friends/guild only apply to private). A solo start still needs a one-knight party and is refused before route creation with `"Missions need a solo party; leave your party first"`; a private or create start admits the current party once every member is present, healthy and in town. A private start pins the shared party invite-only with friends/guild follows, and a Training group cannot start. A create start opens a public party: its authored pre-mission lobby keeps the native invite controls, friend-list joins and the Activities party finder admit members there, and the board's `Join Party` (method 12) matches one open lobby running the same mission and difficulty instead of answering `false` (only when none is open does the stock client offer its own auto-create prompt). The first elevator descent locks the lobby, so no invite or match can join a run already in progress.
- **Shared party run:** a party mission is one mission instance keyed by the party id, so every member enters the same scene and advances through the same authored floors (`CooperativeMissionTest`). The run stores the mode it started with, so later party changes cannot turn a solo attempt into a shared one. Each rider settles the elevator individually with its own receipt and prestige payout, and a settled member leaving does not cancel the shared ride; an unsettled disconnect cancels it for everyone. The graphical `party-mission` scenario proves the stock client forms the party, answers the full-party and solo-start refusals, then renders a private shared Shadow Beast lobby; `party-lobby-invite` opens a public lobby alone and fills it with the client's native invitation, showing both knights in the party HUD. `LobbyPartyJoinTest` covers the lobby invite, party-finder and board-matchmaking joins on the wire. Shared objective counters remain unimplemented.
- **Playable gate routes & objectives:** every imported mission `route.yml` gate except the pinned opening gate and every shared generic/rotating gate is advertised as its client summary in gate-id order. Playability requires a rank mission gate with no owner or prestige requirement, every floor wheel to be a single-wedge `Constant` level wheel (multi-wedge and `Random` wheels preserve their official wedges but are refused until stock floor selection is implemented), every floor wedge to resolve to a bundled map, at least one floor to be a non-lobby level or an authored conversation floor, and every floor either to have one gate-completing elevator or to be a conversation floor (a lobby-only route is accepted only when the last floor settles the mission in dialogue or carries an arrival briefing). Shared gates, prestige/expansion/hidden missions and advertised routes without bundled floors answer Start with an actionable refusal. Conversation jumps keep the open panel until their authored delay delivers the next node, and a final `CompleteMission` response settles the run and forces the authored return, as `pumping_up` proves through Konway's tour in scene 28906 (`PumpMissionFlowTest`). `crossing_chasm_b` trims the trailing Haven wedge and returns home from scene 314; `laboratory_visit` arrives in scene 30893 with its archived briefing. The mission bar shows the single native `o.<missionId>` `PlayerObject.objectives` entry (`ObjectiveConfig` only declares `Simple` and `ReadSystemMail`, with no staged counters in `mission.properties`) and clears on settlement (`MissionFloorSessionTest`).
- **Reserved gameplay folders (`content/systems/`):** `achievements` implements verified client predicates; `arcade`, `events`, `guildhall`, `lairs`, `mission`, and `pvp` are README-only reservations matching reserved Java packages until stock protocol/ownership evidence exists.

Refresh deterministically (add `--check` to verify without writing):

```sh
python3 scripts/content/import_missions.py --source /path/to/exported/config
python3 scripts/content/import_mission_rewards.py --spawn-table /path/to/exported/spawn-table.xml
python3 scripts/content/import_mission_comlinks.py --conversations /path/to/exported/conversation.xml
python3 scripts/content/import_pinned_mission_comlinks.py --conversations /path/to/exported/conversation.xml
python3 scripts/content/import_mission_routes.py --gates /path/to/live-gate-summaries.json \
  --levels /path/to/deployed-levels.tsv
```

The choose-exchange pools come from the installed client's resolved recipes, not from the exported mission rows:

```sh
javac --release 25 -cp "$(ls "$SK"/code/*.jar | tr '\n' ':')" -d /tmp/mission-recipes \
  scripts/compat/NativeConfig.java scripts/compat/MissionRecipeExport.java
java -cp "/tmp/mission-recipes:$(ls "$SK"/code/*.jar | tr '\n' ':')" \
  MissionRecipeExport "$SK" /tmp/mission-recipes-out
cp /tmp/mission-recipes-out/mission-recipes.json content/_internal/mission-recipes.json
java -cp "/tmp/mission-recipes:$(ls "$SK"/code/*.jar | tr '\n' ':')" \
  MissionRecipeExport "$SK" --check content/_internal/mission-recipes.json
```

## Map identity, actors, portals, mechanics, and combat tables

- **`map.yml`:** native ID, type (`town`/`training`/`level`, unique folder names), readable label (does not rename client localization), `defaultSpawn`, and `instances` (1–16 per template, max 64 templates, 128 total instances).
- **`portals.yml`:** separates `entrances` (arrival ID, x, y, degrees) from `portals` (trigger alias, destination map, arrival entrance). Destinations must be walkable and clear of triggers; coordinate-only defaults have no native ID and cannot be targeted by portals.
- **Town destinations:** the unmodified client's town-destination tokens (`training`, `lab`, `hoh`, `haven_town_square`, and the other stock chat commands) map to `content/maps` folder names in `content/shared/destinations.yml`. `haven` always opens the configured `startup-map`; a token left out still opens a town whose title ends in that token.
- **`actors.yml`:** overrides only (shipped files start as `actors: {}`; placements remain in `native/bindings.json`). Discover placement aliases offline:
  ```sh
  java -cp tortodrone.jar org.tortodrone.resources.ContentManager --actors /deployment advanced_training
  ```
  Supported semantic controls: `position: {x, y}`, `facing` (`[-180, 180]`), `monster.health`, `monster.attackIntervalMs`, `monster-type: <catalogue-id>` (validated against `content/monsters/catalog.json`; see [Enemies](enemies.md)), `wander.*` idle motion on Agent and Monster actors, and existing flat fields (`child.health`, `cycle`). Wander uses `wander.kind: uniform-circle`, `wander.radius`, `turn-rate` (radians per second, taken from the stock actor config), plus a constant `wander.evaluation` or paired `wander.evaluation-min`/`-max`, and optional paired `wander.pre-rotation-pause-*`/`wander.post-rotation-pause-*` in milliseconds. Actor creation/removal is not supported in YAML.
- **`mechanics.yml` & `shared/mechanics.yml`:** maps can opt into `content/shared/mechanics.yml` via `shared` in `native/bindings.json` (merges after `combat`/`statuses`/`trap-cycles`, overridden by map-local `mechanics.yml`). Every key must appear in `mechanicFields`.
- **`shared/combat.yml`:** global combat/status rules plus **1,042** grantable equipment stat definitions, **295** shared level tables (`gear.table.<n>.levels.<0-based>`), and **116** defense/resistance/family-damage variants. Costume slots grant no combat stats. Depth-scaled base stats export for depth 0 / MEDIUM. Reproduce or check gear stats read-only:
  ```sh
  java -Dtortodrone.deployment=/tmp/tortodrone-check scripts/build/StockTools.java \
    gear-stats "/path/to/Spiral Knights" content /tmp/gear-stats-fresh.json
  java -Dtortodrone.deployment=/tmp/tortodrone-check scripts/build/StockTools.java \
    gear-stats-check "/path/to/Spiral Knights"
  ```
- **Battle Sprites:** all 27 base/ultimate attacks (1,728 power/damage combinations) are covered (`SpriteCoverageTest`). Skill use plays knight activity 290 (750 ms) and writes the used skill's harness-adjusted recharge to all three pet cooldown slots. Health, charge, speed, resistance, and family-damage perks apply; defense-type perks have no captured defense value and add no defense.
- **Traps & statuses:** `shared/trap-cycles.yml` defines stock presets (`up`, `down`, `warn`, `offset` in **seconds**). Serialized status graphs live in `_internal/statuses.json`; `shared/statuses.yml` permits only existing numeric overrides.

### Combat lab (`test/combat_lab`, 1500)

The committed practice scene is generated by `scripts/compat/TestArenaScene.java` and is the staging map for the `gftest` regression (see [Development](development.md)). Two station rows place 15 live station actors, including all seven alchemy machines and a Sanctuary alchemy shrine, plus the gallery: 24 stock pickup configs (7 Ultra vials, 4 Ultra barriers, 13 capsules) and Heart 3 / Vitapod +30, each on a stock `Respawn Pad` with a 5 s cadence. The 24 consumables spawn parameterized `Item/Drop` actors with each item's own colorized icon, Vitapod +30 spawns parameterized `Item/Equip`, and Heart 3 keeps its stock heart actor; `child.pickup-item` grants the real config for each pad. The rest is a training yard: six real `Training Bag` dummies (2,000 HP), a six-family monster zoo (3,000 HP), five mineral nodes, stock floor hazards, spikes, bramble, the Roarmulus laser and Fire Block, a gold key/Gold 3 door, a pressure plate and a damage-toggle lever that invert the A/B2 spike pair, braziers and an elevator to the PvP arena. Every native binding, shape and field is copied from the stock scene that uses it, so the map authors only placements. A lift/Next Floor elevator is omitted: the single-scene lab has no next floor to serve.

### PvP arena (`test/pvp_arena`, 1501)

The lab elevator is a scene portal into this separate open floating platform, which reuses Crash Site outdoor globals. Its own `mechanics.yml` lifts `player.damage-mask` to 15 so knight attack flags reach every other knight; the lab keeps the default 13. Two `pvp-spawn` tagged pads on opposite sides receive a knight randomly when the stock five-second automatic revival runs, and a paid Spark revival stays where the corpse fell. The arena returns through the elevator to the lab entrance `from_pvp_arena` and adds no PvP respawn to any other scene. Teams, scoring, match state and Lockdown classes are not implemented.

## Town editing

`content/town/` holds static merchant catalogs (`shops.yml`, omitted defaults: count 1, native price `-1`, Energy 0, limit 0, no token), `recipes.yml`, `stations.yml`, `sprites.yml`, `variants.yml`, `accessories.yml`, and `progression.yml`. Opaque native trees live in `_internal/town-definitions.json`.

- **Closed station kinds:** `OpenShop`, `OpenDepot`, `OpenAuction`, `OpenCrafter`, `OpenCatalogCrafter`, `OpenGuildCatalogCrafter` (latent until guild halls exist), `OpenUnbinder`, `OpenAccessorizer`, `OpenVariantMaker`, `OpenHarnessInstaller`, `OpenArsenal`. Unknown kinds fail startup.
- **Scene prop stations:** a native dungeon prop with a craft action is bound by the scene import itself (`The Sanctuary` 357 binds its alchemy shrine from entry 41), not by a `stations.yml` row. The import writes `town-kind`, `station-group`/`type`/`name`/`title`/`model`, and, for a catalogue station, the comma-separated `station-recipes` in **native order**: the stock client requests a recipe by the index it was shown, so reordering that list changes what players buy. Only craft kinds qualify; shop, depot, and arsenal props still need a prepared catalogue row.
- **Hall of Heroes 2–4★ catalogs:** 27 `Rule/Hall of Heroes/<Family> <2|3|4> Star` catalogs filter the 9 captured 5★ families with stock tier prices (250 / 1,000 / 4,000 / 10,000 / 25,000 crowns); current Town maps place only 5★ mannequins.
- **Sprite harnesses (`town/sprites.yml`):** prerequisites and recharge modifiers come from stock configs; 8,000 / 32,000 / 128,000 crown prices follow the [Battle Sprites wiki](https://spiralknights.fandom.com/wiki/Battle_Sprites#Harnesses) (pending a live purchase capture). Purchases verify prerequisites inside the currency transaction; GM sprite level changes fill skipped perk draws without rerolling earned perks.

## Live economy administration

Supply Depot and Auction House state lives **only in PostgreSQL**, administered live via the WebUI (game-client GM status does not expose economy admin APIs).

### Supply Depot
- **One-time seed:** fresh databases install all **328** captured offers from JAR resource `seeds/supply-depot.json` (seed version 1, pinned SHA-256). All 328 offers are deliverable (including timed slot/heat/coin upgrades and `Heater Shield`, `Omega Shell`, `Big Angry Bomb`). Restarting or editing/clearing offers never reseeds.
- **Rank availability:** swords/guns/bombs/helms/armor/shields unlock by rarity at ranks 3-1 (1★), 4-1 (2★), 5-2 (3★), 6-2 (4★), and 8-2 (5★); Sprite eggs unlock at 3-1 (`ItemCodes.bvQ`); materials/usables/accessories/keys/tickets are always available. Purchases enforce the same rank gate as catalog listing.
- **Special slots (no schema change):** PvP shield (slot 14) persists in `item.pvp-shield.<world>` metadata (reserved for future PvP; saved in named loadouts). Vitapods (slot 12 dungeon gear) persist in `item.dungeon.<world>` (+40 max HP per tier; equipping a lower/equal tier is refused).
- **Transactions & limits:** `town_purchases` tracks lifetime purchases per knight and item config. Purchases validate revision, price/currency, balance, grantability, and limits inside one database transaction against server-issued quotes.
- **Promotions:** no automatic daily/featured sales ship by default. Administrators schedule promotions in UTC Unix ms (**start inclusive, end exclusive**; overlapping uncancelled windows on one offer are rejected; `promotionOnly` hides offers outside promotions). Genuine comparison prices trigger native `_originalPrice`/`_sale`; featured/active promotions set `RankGood.special` and native `promoDetail` countdowns (`m.promo_hours_left` < 36 h, else `m.promo_days_left`).

### Auction House and mail retention
- **Auctions:** durable escrow, 5% rounded bid increments, 4/12/24/48-hour durations, fees/refunds, watches, expiry, and mail settlement. Ordering compares price per item and avoids history-cap truncation. Scheduled future publication is a Tortodrone admin extension.
- **Online outbid refunds:** credit online authenticated bidders inside the bid transaction and publish `PlayerObject.outbid` + `auction:m.note_outbid` after commit (cleared on My Bids); offline/overflowing bidders receive refund mail.
- **Time-left buckets:** approximate 5 min / 1 h / 4 h / 24 h boundaries (48 h = Very Long). Last-minute bid extension remains disabled (evidence-blocked).
- **Mail retention:** inbox letters purge 30 days after send. Unaccepted player-to-player attachments return once to the sender with a fresh 30-day window; Auction/system/staff mail deletes with attachments. Letters past the native 500-row inbox view remain stored until the 30-day purge.

## Native map import

### Local Crash Site playtest

Releases bundle Crash Site (`398`, version `2008859103`) and Rescue Camp (`217`/`218`). No manual map import is needed:

- **Direct-Haven onboarding:** a new knight enters a private Crash Site automatically. Completing the final exit and floor report transitions directly to **Haven (1)** at rank **2-1** (matching the 2026-11-05 new-player update), delivering the `"Welcome to Haven!"` Spiral HQ letter with a Proto Bomb attached. Heat, completion, rank, letter, Haven access, and return location commit atomically once (no skipped-mission receipts/prestige). Existing Camp checkpoints remain intact; from Haven, `securing_camp` forces travel to Rescue Camp 217, `first_contact_b` forces travel to Camp 218 and opens its comlink, and other supported rank 1 opening cards follow their stock card/travel rules (rank 2+ repeatable cards also replay).
- **Tutorial combat:** monsters use native depth-0 stats (Proto hits 10/10/13 sword, 6 gun) and flinch on major hits or interruptable attacks (charges are not interrupted). After the free emergency revive, death restores 200 HP in place after 4 s. The Ironwood Giant pays its authored Shutdown spawns (17 crowns, 110 floor heat). A monster dispatches its authored `Monster/Loot Drop` choice and size from the shared monster tables: `primary` pays loot, crowns, shared `Treasure/Health/Monster Health` (mini 20%, small 25%, medium 30%, large 100%), and heat, while `health`, `pickups`, `crown`, `breakable`, `tutorial`, `horde`, and `none` run their native branches. Monster pickup draws exclude vials. A broken breakable object pays `Treasure/Breakable Object/Breakable Object Loot` per member. Monster crown and heat ladders carry their native `modifyForDifficulty` flag, so both bounds scale by the mission reward scale (Easy 0.8, Medium 1.0, Hard 1.25) and `Easy` is the stock client's default. Hearts heal on the vacuum claim; at full health the heart stays put and fires the native `Player/Max Health` effect once per range entry, so the hurt knight picks it up on the next tick without stepping away.

Preflight check (verifies content/route prerequisites, not gameplay):

```sh
./gradlew build
java -cp dist/tortodrone.jar scripts/build/CheckOpeningDeployment.java dist
```

Expected output includes `PASS: verified opening content`, scene 398 at entrance `2659` / `(-21, -69.5)`, and Haven 1 at `(1, -30.5)`.

**Manual playthrough (disposable test account):**
1. Start the server (`./dist/tortodrone.sh --nogui`) and run `account create CrashTester` in the console.
2. Log in with the unmodified client and create a **new knight** (must enter private Crash Site automatically).
3. Play through Rhendon's conversations, mechanisms, ambush, and Ironwood Giant; wait ~5 s for both final doors, take the exit, and confirm arrival in Haven 1.
4. Log out and reselect the knight: Ready Room → Return to Game must land in Haven without replaying the tutorial or double-granting rewards. (An incomplete Crash Site run restarts at its entrance.)
5. For GM scene previews only: `/sgo 398` (Crash Site) or `/sgo 217` (Rescue Camp).

Note: atomic direct-Haven handoff, rollback/retry, and reconnect are covered by focused session tests; the earlier graphical check verified the older Crash Site → Camp route.

### Import procedure

To import a new cached `scene.dat` read-only from a built source checkout (supply verified `zone-id` and `zone-name`; cached scenes do not carry zone ownership):

```sh
java scripts/build/MapImport.java /path/to/game /path/to/scene.dat /deployment map_name 1 %town:m.haven
```

This invokes `StockTools scene` into disposable staging, then runs the packaged installer:

```sh
java -cp dist/tortodrone.jar org.tortodrone.resources.MapImport \
  /prepared-native-map /deployment map_name /path/to/read-only-game
```

The installer validates the full candidate and publishes atomically, refusing live deployments, duplicate scene IDs, or occupied folders. Review `native/import-report.txt` for unsupported actors/actions (missing references such as Laboratory key `1065` are never guessed) and wire portals explicitly. See [Map pipeline](MAP-PIPELINE.md) for `compileMapsFromSource` and `collision.bin`.

## Database baseline and content updates

- **PostgreSQL schema:** the baseline is schema 1, created under an advisory lock and marked in `metadata` and `schema_migrations` (`SchemaMigrations`). Ordered migrations run in one transaction. Missing-marker, unknown, or newer schemas are refused untouched, and pre-PostgreSQL SQLite data is unsupported. Use console `backup` for live `pg_dump` snapshots under `data/backups/`.
- **Content updates:** offline build preparation updates recognized unmodified defaults and stops on conflicting customized files (printing conflicting paths; no `.proposed` files). Validate candidates with `ContentManager` before swapping while stopped.

## Consumables: confetti, fireworks, instant/spawn/lift items, and Auction counter

- **Confetti (14 variants), Fireworks (81), Jar O' Fireflies:** Arsenal → Usable → Use checks ownership/auth/revision, consumes 1 atomically in one transaction, then plays native activity `267` (confetti: 300 ms land, 1,600/3,100 ms clear, Dark Harvest timestamp-seeded trick 3,500 / treat 1,600; fireworks: 300 ms launch, 500 ms clear, 6 s detached effect; fireflies: 800 ms release, 1,600 ms clear, 5 colors). Busy use returns `e.not_use_busy`; damage/shock/departure interrupts without refund (`AnimatedItemSessionTest`, `SceneItemUseTest`, `ConfettiSessionTest`).
- **Instant, SpawnActor, and Lift items:** Hearts heal native `40`/`80`/`120`/`10,000` (at full health, animation plays without consuming); Lethal Damage applies `100,000` damage and its stock `UnlockAchievement CASINO_WHAMMIE` step grants that hidden achievement in the same transaction as the consumption. Spawn-actor props (4 bucket/pillow/pie-pan items) place static props; Lift items reuse native carry/throw.
- **Disabled / unsupported items:** Crowns, Arena Autotarget Off, Lockdown shields, Mystery Lockbox, guild bonds, member/storage upgrades, and furniture placement remain unusable (hall theme/environment tickets store bounded strings only). See the [item support matrix](data/item-support.csv).
- **Haven Auction counter:** placed entry `3733` opens the Auction House via `forceClientAction` (`ControllerAction("auction", "")`) with transformed capsule geometry and unrotated heading.
- **Style kits (75 personal color/eye/height kits):** native Use consumes one, applies the style, and saves the unlock in per-world integer metadata (`seeds/style-kits.tsv`). Style Kit reapplies unlocked styles for 1,000 crowns (`StyleSessionTest`, `StyleCompatibility`).

## Lockboxes and Prize Boxes

The [box support matrix](data/box-support.csv) audits all **254** native definitions: **247 enabled** (230 with archived/estimated pools, 17 keeping native key config) and **7 disabled** (6 internal templates + empty Mystery placeholder). Historical resource graphs and wiki estimates are **not verified current official server drop rates**.

### Player interaction, protocol, and limitations

- **Opening:** Arsenal → Usable → Open/Unlock With calls native `ItemMarshaller` method **13** (service 9, object 3) with `[boxInstanceId, keyOption, ResultMarshaller]`: option `0` = Silver Key (standard Lockbox) or Slime Key (Slime Lockbox); option `1` = Silver Key (Slime Lockbox); option `-1` = keyless Prize Box. Shadow Keys (`SHADOW_KEY`) are never accepted. Keys are consumed from the lowest-ID eligible stack of the selected type. Method 12 is GM Spawn All; method 14 is Gift Box unwrap; method 15 is ordinary Use; method 6 returns stock spawn-table references.
- **Presentation & commit:** one database transaction checks auth, ownership, revision, and full-bundle inventory capacity (refusing cleanly if full), consumes box/key, grants all rewards, and increments revision. After commit, the server publishes `itemAcquireDelay=7500`, inventory DSet events, actor activity `265` (8,250 ms south-facing reveal with `[boxConfig, ...distinctRewardConfigs]`), `itemAcquireDelay=0`, and callback method 1 with `HashMultiset<Long>` of awarded instance IDs/deltas. A 256-entry per-session receipt cache guards replayed listener tokens.
- **Timed & special rewards:**
  - Weapon-slot (30 d), trinket-slot (30 d / 2 d), Heat Amplifier (1/2/7/30 d, 1 active, 2× heat), and Krogmo Coin Booster (1 d, stacks up to 6; Coliseum rewards unavailable) tickets drop as inactive `UpgradingItem`s and activate/extend via native Use.
  - Disguise prizes (4 items) persist 30-day `LevelItem` deadlines in `item.expires.<id>` across trade, gifts, escrow, and restarts (`InventoryExpiryTest`).
  - Furniture drops as undeployed `FurniItem` records (placement awaits design-room/guild-hall support).
  - Nested prize boxes drop unopened; Untimely Scythe retains custom color triplets.

| Box / mechanic | Stock evidence | Tortodrone coverage |
| --- | --- | --- |
| Iron, Mirrored, Copper, Silver, Gold, Steel, Platinum, Titanium | Native Silver Key option; no official odds | Enabled approximations with box-specific pools |
| Numbered/colored Slime Lockboxes | Native Slime Key **or** Silver Key | All playable editions enabled separately (00G estimated) |
| Seasonal / promotional / Anniversary Prize Boxes | Native `NONE` key | All indexed playable editions enabled separately |
| Lucky Prize Box | March 2024 announcement (keyless, unbound) | Enabled historical pool including furniture |
| Forge Prize Boxes | Native keyless; incomplete official pool | 6 tiers enabled with documented local estimates |
| Surprise Boxes | Historical announcements (nested box, Confetti, Stately Cap) | Archived nested boxes and extra rolls retained |
| Gift Box | Native method 14 | Existing wrap/unwrap preserved |
| Shadow Key | Distinct `SHADOW_KEY` | Never accepted for Lockboxes |

### Readable loot YAML (`content/loot/boxes/**/*.yml`)

Each file maps readable item IDs under `boxes:`. Shared repeated groups live in `content/shared/loot/groups.yml` (`{shared: <name>}`), and identical whole boxes live in `content/shared/loot/boxes.yml` (`{shared: <name>}`). `coverage.yml` records the 7 disabled entries.

Illustrative `custom` example (not official Iron Lockbox odds):

```yaml
boxes:
  lockbox:
    kind: keyed
    acceptedKeys: [silver_key]
    status: custom
    evidence: "Administrator-authored example; not official Spiral Knights odds"
    guaranteed:
      - {item: brimstone, quantity: 2, binding: bound}
    groups:
      main:
        chance: "100%"
        rolls: 1
        entries:
          - weight: 3
            rewards:
              - {item: calibur, quantity: 1, binding: unbound}
          - weight: 1
            rewards:
              - {group: materials}
      materials:
        chance: "100%"
        rolls: 1
        entries:
          - weight: 1
            rewards:
              - {item: brimstone, quantity: {min: 3, max: 5}, binding: bound}
      bonus_sparks:
        chance: "2%"
        rolls: 1
        entries:
          - weight: 1
            rewards:
              - {item: spark_of_life, quantity: 1, binding: unbound}
```

- `main` and `bonus_*` are root rolls; other groups execute only when referenced. `chance` (percent string, up to 4 decimals) gates the group once, followed by `rolls` independent weighted picks (`weight / sum(weights)` within that group).
- `binding` is `bound`, `unbound` (rejected for native locked items), or `catalog`. Statuses are `verified`, `approximate`, `custom` (all three enable opening), `incomplete`, `unsupported`, and `unresearched`. Cycles, empty main pools, and key mismatches against `_internal/box-bindings.json` fail startup.

Verification commands:

```sh
./gradlew testUnit -PunitTests=BoxCatalogTest,BoxOpeningTest,BoxPoolsTest,BoxOpeningSessionTest,BoxExpansionTest,InventoryExpiryTest
java --enable-native-access=ALL-UNNAMED \
  -cp 'dist/tortodrone.jar:/path/to/Spiral Knights/code/*' \
  scripts/compat/BoxCompatibility.java '/path/to/Spiral Knights'
python3 scripts/content/index_box_support.py
```

### Approximation policy and sources

223 enabled definitions retain archived `spawn_table.xml` graph structures verified numerically against `content/_internal/box-expectations.json` (`BoxExpansionTest`). The remaining estimated pools document their sources and assumptions explicitly:

| Definition | Sources & retained structure | Explicit estimates |
| --- | --- | --- |
| Iron & 6 monthly metal boxes | [Lockbox wiki](https://wiki.spiralknights.com/Lockbox) | Shadow Key 1%, aura 1% when listed, Iron modifiers 5%, remainder accessories; standard/Divine/Volcanic/Prismatic 90/4/4/2 |
| Mirrored | Same wiki (16 eyes + Extra Tall/Short) | Equal 1/18 choice |
| Titanium Vial Bandolier | [Vial Bandolier wiki](https://wiki.spiralknights.com/Vial_Bandolier) (7 status styles; Luck excluded) | Equal 1/7 choice |
| Slime 000 | [Slime wiki](https://wiki.spiralknights.com/Slime_Lockbox), [Node Slime Mask](https://wiki.spiralknights.com/Node_Slime_Mask) | Costumes/accessories/equipment 50/30/20; Divine 4%, 6 original colors 16% each; fireworks 20/10/5%, confetti 50% (1–3), bound 2-day trinket 2% |
| Slime 00G | [Slime wiki](https://wiki.spiralknights.com/Slime_Lockbox) | Weights 66/66/32/32/1/3 and aura/trinket branches estimated from archived 00F; equal edition colors |
| Surge | [Surge wiki](https://wiki.spiralknights.com/Surge_Prize_Box), [Sept 2012 promo](https://wiki.spiralknights.com/Surge_Prize_Box_Promotion_September_2012) | Four 25% main quarters, Hacked Aura as independent 1.5% bonus, 5% upgrade roll (62/31/6/1), tickets 60/30/10, confetti 1/2/3 at 45/50/5 |
| Complete Solstice | [Forum #125417](https://forums.spiralknights.com/en/node/125417), [June 2026 promo](https://wiki.spiralknights.com/Solstice_Prize_Box_Promotion_June_2026) | Wings estimated 0.5% then normalized over 100.5%; 40% bonus; 1 of each confetti guaranteed |
| Complete Katastrophe (2019) | [Katastrophe wiki](https://wiki.spiralknights.com/Katastrophe_Prize_Box), [Aug 2019 promo](https://wiki.spiralknights.com/Katastrophe_Prize_Box_Promotion_August_2019) | Category weights 0.5/1.5/4/10/20/22/20/22, uniform within category, unbound |
| Forge (6 tiers) | [Forging Data #93101](https://forums.spiralknights.com/en/node/93101), [Forge wiki](https://wiki.spiralknights.com/Forge_Prize_Box) | Bound bundles; crystals `1×/2×/3× base` (5/10/15/20/25/25) at 50/49/1; sparks 0/2/4/6/8/10; Dim orb 33.3%; 1% upgrade (100/50/10/1); Radiant Shadow Key 0.1% |
| AeroTech Mk II | [Aug 2026 promo](https://wiki.spiralknights.com/AeroTech_Mk_II_Prize_Box_Promotion_August_2026), [Forum #125556](https://forums.spiralknights.com/en/node/125556) | Category weights 1/2/5/5/8/15/15/30/19, uniform within category, unbound |
| Lucky / Surprise / Golden Slime | [Lucky Mar 2024](https://wiki.spiralknights.com/Lucky_Prize_Box_Promotion_March_2024) (40/30/5/8/8/7/2), [Apr 2014 Steam archive](https://store.steampowered.com/news/posts/?appids=99900&enddate=1396561916), [June 2016 Casino](https://store.steampowered.com/news/app/99900/view/2882822940992219027) | Archived pools retained with furniture/nested boxes; native config verifies key option order |

Native config naming notes: Dapper Combo → `pipe_and_mustache_*`, Bomb Bandolier → `bomb_bundle_*`, Helm-Mounted Display → `power_scanner_*`, Dread/Seraph Wings → Hexagram/Seraphynx bindings.
