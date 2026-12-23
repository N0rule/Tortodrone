# Admin dashboard & GM tooling plan

Plan and status for answering the **unmodified** client's admin wire methods: the retail F3
`AdminDashboard` window and the stock GM dot-chat commands. Baseline `0.44.27` (`c2ac71ac`).
Wire ids below were re-read from the installed jars (`20261218170451`) with `javap`; the command
names come from the installed `ProjectXChatDirector` decompile.

## Verified contract

- Admin service: `com.threerings.projectx.admin.data.ProjectXAdminMarshaller`, bootstrap index
  **13** ([SessionCodec.java](../modules/protocol/src/main/java/org/tortodrone/protocol/SessionCodec.java)).
- 55 marshaller methods. Most calls carry a `ConfirmMarshaller` listener; gear level-up and a few
  others carry a `ResultMarshaller`. The argument list is the last element.
- The dashboard sends only a handful of those methods; everything else is sent by dot-chat
  commands. Both paths must be answered the same way.

| Id | Client caller | Arguments | Tortodrone |
| --- | --- | --- | --- |
| 1 | `/accessorize` add | `int slot, String config` | done |
| 4 | `/accessorize` clear | `int slot` | done |
| 6 | `/item`, F3 Item Creator | `ConfigReference, int, boolean, int` | done |
| 7 | F3 Sprite Creator | `ConfigReference` | done |
| 8 | `/fire`, F3 Effect Firer | `ConfigReference` | done |
| 11 | `/guildinfo` | `Name` | **missing** |
| 12 | `/who` | `Name` | done |
| 14 | `/get_values` | — | **missing** |
| 15 | `/item_pack` | `String, Name` | missing |
| 16 | `/grant` | `int` | done |
| 21 | `/kick` | `Name` | done |
| 22 | `/lbroadcast` | `String, String` | **missing** |
| 23 | `/level_up` | `int, int` (Result) | done |
| 24 | `/move`, Place Browser | `int, int` | done (scene-local) |
| 27 | `/pgo` | `Name` | done |
| 28 | `/sgo` | `String` | done |
| 30 | `/zgo` | `String` | done |
| 31 | `/pbroadcast` | `String` | **missing** |
| 32 | `/rename_guild` | `String, String` | **missing** |
| 37 | `/reboot` | `int, String` | **missing** |
| 39 | `/depth` | `int` | missing |
| 40 | `/toggle` | `int flag, boolean set` | done |
| 41 | `/heat` | `int, float` | done |
| 42 | `/level` | `int, int` | done |
| 43 | `/toggle_progress` | `int, boolean` | missing |
| 44 | `/set_rank` | `int, int` | done |
| 45 | `/sprite_level` | `int` | done |
| 46 | `/sprite_power` | `int, int, int` | done |
| 47 | `/sprite_ultimate` | `int, int` | done |
| 48 | `/skiptohaven` | `Name` | missing |
| 49 | `/spawn`, `/spawnally`, F3 Actor Spawner | `ConfigReference, boolean` | done (no allies) |
| 51 | `/summon` | `Name` | done |
| 55 | `/unlock_achievement` | `String, Achievement$Type` | done (selected knight only) |

The remaining ids belong to grants, gifts, rewards, missions, expansions, node/peer operations and
other tools (`2, 3, 5, 9, 10, 13, 17–20, 25, 26, 29, 33–36, 38, 50, 52–54`). `Achievement$Type`
is already decoded as an ordinal with 66 values
([SessionDecoder.java](../modules/protocol/src/main/java/org/tortodrone/protocol/SessionDecoder.java)).

## Tokens and badges

`ProjectXTokenRing` in the installed build: `ADMIN = 1`, `INSIDER = 2`, `HAS_BOUGHT_COINS = 4`,
`SUPPORT = 8`, `TESTER = 16`. The client derives:

- `supportPlus` = `1 | 8` → Sprite Creator, Actor Spawner, Peer Administrator, Server
  Configurator, Node Commander, Runtime Adjuster, Bulk Mailer, and every support-gated command.
- `isAdmin` = `1` → F3 Effect Firer, F3 Load Tester, Edit-menu config/resource editors.
- `isUnlimited` = player flag `64` **or** token `16`. This is why `TESTER` is never granted: it
  cannot be turned off from chat.

`PlayerObject.Qr()` (icon): flag `256` → Game Master icon; else `ADMIN` and flag `4` clear → OOO
shield; else the normal badge. Flag `256` is display-only: it also makes the published name a
`GameMasterName` (which is what the archive build's guild-invite refusal keys on).

The server publishes that same derivation in `ProjectXOccupantInfo.type`
([OccupantBadge.java](../modules/core/src/main/java/org/tortodrone/core/character/OccupantBadge.java)),
so clearing `256` with `/toggle gm` swaps the visible badge to OOO (or to normal while stealth is
on) for every observer, and a non-GM account with the admin token can show the OOO shield. A badge
change republishes the occupant entry; the account role still governs scene permissions.

Decision implemented: GM accounts publish **`9`** (`ADMIN | SUPPORT`), players publish `0`, and
the badge is the per-knight flag `256`. The stored value lives in the existing `metadata` table
under `knight.flags.<worldId>`; an absent row means the role default (`256` for a Game Master,
`0` otherwise), so clearing the badge is an explicit stored `0` rather than a role change. The
published value is the stored bits | tutorial `32` | inspection `1024`. Toggles that are not
stored (tutorial and inspection) are refused by id 40, and the world revision is bumped so cached
profiles invalidate.

## Current coverage

Twenty-three of 55 methods are answered ([AdminHandler.java](../modules/server/src/main/java/org/tortodrone/server/network/AdminHandler.java)):
accessories, item creation, sprite creation and setters, crowns, rank, gear heat/level/level-up,
spawn, the people commands, effect firing, player flags and achievement unlocks. Documented in
[commands.md](commands.md). Everything else returns
`Placeholder: this admin tool is not implemented yet`, and every failure now logs the method,
arguments and reason at `INFO` (successes at `DEBUG`).

## Reported failures (2026-12-23)

### Sprite Creator → Drakon → disconnected

Evidence from `dist/data/logs/latest.log` (read-only, owner run):

- `06:29:28` the knight entered `haven_town_square`; `06:29:29` subscribed to scene oid `7`.
- `06:30:08` subscribed to party object `1600000003` (a place change had started; the client
  unsubscribes from the old place first).
- `06:30:12` `Protocol/I/O rejected: Unauthorized movement input` — the connection was closed by
  [SceneInputHandler.java](../modules/server/src/main/java/org/tortodrone/server/network/SceneInputHandler.java).
- the `town_sprites` and `town_equipped` tables in the then-current SQLite database were
  **empty**: no sprite was ever created.

So the sprite create was not the cause and did not commit. The defect was the disconnect itself:
between "left the old place" and "entered the new place" the client legitimately still has
movement frames in flight. Fixed in Slice 0: unattributable input is dropped with a rate-limited
`DEBUG` line (the session stays open), while the decoder still rejects malformed frames.

### Sprite Creator → Drakon, Divine → disconnected

Selecting a **derived** sprite config sends more than a name: the stock editor exports the
derived config's resolved values as the `ConfigReference` argument map, and `Drakon, Divine`
includes an `int[]`. The bounded decoder had no `[I` case, so the invocation was rejected as
`Unsupported event value` before dispatch and the session closed (`reason=server closed or session
invalidated`), with no `Admin tool invoked` line. Fixed by decoding `int[]` with a 1024-element
bound (`SpriteReferenceDecodeTest`). The graphical `admin-tools` scenario now selects the tree node
instead of injecting a reference, so it covers the real argument map the panel streams.

### F3 dashboard → empty white window on a Wayland session

On the owner's Wayland desktop (niri) the dashboard opens as a blank white window while the game
itself renders normally. Neither the panel nor the server is at fault: the game window is GLFW,
which draws its own surface, while the dashboard is AWT/Swing, and under a Wayland session X11
clients run through XWayland, which never reparents them. `sun.awt.X11.XWM.isNonReparentingWM()`
returns true only when `_JAVA_AWT_WM_NONREPARENTING` is set or the window manager is
Compiz/LG3D/CWM — niri is not recognised, so AWT waits for a reparent that never happens and never
paints the window.

Confirmed with a plain Swing window (no Tortodrone code): a `JFrame` with a coloured content pane
is white with the variable unset and paints correctly with it set; a later `repaint()` or
`printAll()` does not rescue an already-mapped window, so this cannot be worked around from the
dashboard code.

Fix (host side, before AWT initialises — `XWM` reads the environment, there is no `-D` equivalent).
With the existing Steam launch option this becomes:

```
_JAVA_AWT_WM_NONREPARENTING=1 sk-nopad %command%
```

or export it wherever the launcher that starts the client JVM is started. Every automated
graphical client already sets it (`ClientCheckHarness`), and the checked-in dashboard captures come
from `printAll`, which renders offscreen regardless — so automated runs never showed the defect and
cannot detect it either; the on-screen window is what differs.

### Actor Spawner → "not implemented"

`content/monsters/catalog.json` holds **253** types: **222 spawnable**, 31 refused with a reason
(`no-actor-config`, native actions we do not execute, and a few unverified fire-action shapes).
The F3 list is the client's own `ActorConfig` registry — every prop, NPC, PC and unsupported
monster in the build — so most entries are not monsters, and 31 of the monsters are refused by
design. Monsters are a deep group in that tree (`Character` → `NPC` → `Monster` → `Beast`/`Boss`/
`Undead`/…, where 214 of the 222 spawnable types live), while `Bomb/…` and `Bullet/…` are actor
configs that sort first, so use the filter box above the tree rather than scrolling.
The server's messages are `Unknown monster type: X`, `Monster type <id> is not implemented:
<reasons>`, `Monsters can only be spawned in a level scene`, `Ally spawning is not implemented`,
and (for a malformed request) a decoder rejection that closes the connection. Unknown/ambiguous
references now point at the console `monsters [filter]` listing, which prints catalogue ids,
native configs and refusal reasons.

`Placeholder: this admin tool is not implemented yet` can only come from a method id outside the
allowlist (49, 8, 40 and 55 are handled), and every admin call now records its method and argument
summary, so a retry distinguishes unsupported panels from catalogue refusals.

## Slices

### Slice 0 — make the reported tools usable and diagnosable (done)

1. **Ignore unattributable input instead of disconnecting.** `SceneInputHandler` accepts a frame
   only when the session is subscribed, entered, and the frame's oid is the current scene oid;
   everything else is dropped with a rate-limited debug line. Frames for `departedSceneOid` keep
   being dropped until the new place is entered. Real malformed frames still fail in the decoder.
2. **Log admin invocations**: service, method id, reference name/clamped argument summary, and the
   failure text, at `INFO` (failures) and `DEBUG` (successes). Never log chat text or secrets.
3. **Actionable spawner failures**: name the accepted set and point at a listing command. Add a
   console `monsters [filter]` command (same shape as `items`) that prints supported type ids.

Acceptance: a unit test proves pre-enter/foreign-oid movement frames leave the session open and
change no position, while a malformed frame is still rejected; `AdminServiceTest` covers the
unknown/unsupported spawn reasons; `./gradlew testUnit -PunitTests=...`.

### Slice 1 — GM role and `/toggle` (done; storage in metadata)

1. Publish tokens `9` for GM accounts, `0` otherwise, never `16`.
2. Store per-knight client flags in the existing `metadata` table (`knight.flags.<worldId>`),
   avoiding a schema migration while keeping the same transaction and revision bump. Published
   flags = stored bits | tutorial `32` | inspection `1024`. An absent row is the role default
   (`256` for a GM, `0` otherwise), so a GM can clear the badge without losing the role.
3. Implement `SET_FLAG` (id 40) with a per-bit allowlist: `1, 2, 4, 8, 16, 64, 128, 256, 512,
   2048, 8192`. `256`, `2048` and `8192` stay staff-only; unknown bits are refused. The GM role is
   re-checked in the same storage transaction, and the change is audited.

Acceptance: add/clear round-trips, persistence across reconnect, refusal for non-GM and unknown
bits, published `flags`; one graphical run confirming the F3 tool list and that the badge, the
OOO shield (256 cleared, stealth clear) and stealth (flag 4) look right.

`scripts/graphical-test.sh admin-tools` seeds a GM knight, opens the real F3 dashboard
(`GlobalControls` action `DL` behind the same stock permission gate as the key release), creates
the derived `Drakon, Divine` battle sprite through the stock **Sprite Creator**, and spawns the
catalogued `chromalisk_whelp` type through the stock **Actor Spawner**. It asserts the client's
live state
(`PlayerObject.sprites`, a `Monster` with the resolved native actor config) and captures both
dashboard panels plus the spawned monster in the scene. This proves the panels themselves, not
only the wire methods the console commands use.

### Slice 2 — in-scene flag effects (done)

Player flags are not actor flags, so the scene translates and enforces the ones with server-side
meaning. `WorldSession.publishClientFlags` pushes the stored bits into the current membership
(`SceneMembership.playerFlags`), and `SessionRuntime.attach` re-applies them on scene join, so a
reconnect, house or level transition never loses an effect:

| Player flag | Native actor flag | Server effect |
| --- | --- | --- |
| `1` invincible | `Dungeoneer.INVULNERABLE` (512) | damage from `SceneSimulation.playerHits` is refused |
| `2` invisible | `Knight.INVISIBLE` (8) | excluded from `playerTargetable` (monsters and traps) |
| `8` uncollidable | `Knight.UNCOLLIDABLE` (16) | `TownMovement` ignores static and dynamic geometry |
| `16` fast | `Knight.FAST` (32) | translation speed ×3 |
| `64` unlimited | — | publish-only: this server has no energy-charge cost path to skip |

`stealth` (4), `debug` (128) and `monster_number` (512) stay client-display only. The native bits
are published on the pawn, so the client reacts to the same flags it always used; those flag
visuals were not part of the graphical run.

Acceptance: `PlayerFlagEffectsTest` (pawn bits, invisible targetability, invincibility damage
refusal, clearing) and the extended `MovementCollisionTest` (fast ×3, uncollidable through a solid
wall), plus the graphical `admin-tools` scenario below.

### Slice 3 — small GM tools (8/40/55 done; guild/reboot/broadcast deferred)

- `FIRE_EFFECT` (8) **done**: a bounded config name is published as one `SceneEffect` at the
  caster; malformed names return a callback failure instead of closing the connection.
- `UNLOCK_ACHIEVEMENT` (55) **done for the selected knight**: ordinal-keyed, reusing
  `AccountAchievements` and the existing `achievementChanges` publication; unknown ordinals are
  refused, and cross-account publication is deferred.
- `GET_GUILD_INFO` (11), `RENAME_GUILD` (32, staff policy bypass with audit), `SCHEDULE_REBOOT`
  (37: countdown broadcast, then the existing console restart path).
- `GET_VALUES` (14) read-only; `LANGUAGE_BROADCAST` (22) through the existing broadcast path;
  `PEER_BROADCAST` (31) answered with "no peers on this deployment" rather than silence.

### Deliberately not built

Node and peer administration, prefab/scene testers and saver, the generic server-configurator
editor, the load tester, and the Place Browser: they assume a multi-node retail deployment or
client-side content authoring we replaced with YAML, or need whole admin objects for less than the
WebUI already shows. Bulk mail stays in the WebUI player-mail campaigns. Gifts, rewards, missions,
item packs, progress flags, depth and expansions stay refused until each has verified content
support.

## Risks

- Token `9` only changes what the client draws and offers; the server re-checks the GM role on
  every call, so it adds no authority.
- `unlimited` (64) is publish-only: no server path charges energy, so the flag cannot be
  enforced until one exists. `stealth`, `debug` and `monster_number` remain client-display flags.
- F3 config editors stream a derived config's resolved values as reference arguments; the server
  decodes them but applies the config name only, so editing fields in those panels does not change
  what is created.
- Flag rows live in `metadata` and are validated by `ClientFlags.storable`; unknown or
  server-computed bits must stay out of storage, or a reconnect would fail the profile load.
- `/unlock_achievement` names another knight only to be refused: unlocking across accounts needs
  a target publication path, not a silent write to the caller's account.
