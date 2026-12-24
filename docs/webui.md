# WebUI

The shared HTTP listener (`webui/content_url-port`, default `8080`) serves two framework-free ES-module applications from the deployment's `webui/` directory (the repository's `webui/` sources copied verbatim by `./gradlew buildWebui`), with no build step and no external network requests:

- **Player portal (`/`)** — `webui/index.html` and `webui/assets/portal/` (plus shared `/assets/`). Players register game accounts, sign in, inspect their knights, change passwords, and delete knights.
- **Administration panel (`/admin/<secret>/`)** — `webui/admin/app/` with admin-only modules under `/admin/<secret>/assets/`. `/admin`, `/admin/`, and wrong secrets return a plain `404` without redirecting. The per-installation 192-bit URL-safe secret is stored in the deployment schema (`settings` table) and printed **only** on the local server console (at startup while setup is pending, and via bare `webui` thereafter) — never in log files, log streams, audit trails, or unauthenticated responses.

### Roles and transport

- **Roles:** `VIEWER` monitors status, sessions, and logs; `MODERATOR` inspects accounts/knights and disconnects sessions; `ADMINISTRATOR` mutates accounts, economy, content, and process lifecycle. Navigation hides unauthorized pages and the server re-checks every request.
- **Transport:** same-origin only, HttpOnly SameSite session cookies, and session-bound CSRF tokens on every write. Portal and admin cookies use distinct names, session tables, and cookie paths (`/admin/<secret>/` for admin), so a player session can never authorize admin routes. See [Operations](operations.md#secure-webui-setup) for direct HTTP and TLS reverse-proxy deployment.

## Player portal

- **Accounts:** uses the game's username/password validation, password transform, and 1,000-account limit (no email field; never grants GM). Changing a password from any source revokes existing portal sessions. Login and registration use separate per-address rate-limit windows.
- **My characters:** displays one row of three cards (`CharacterStore.MAX_KNIGHTS`, stacking to one column on narrow screens) showing name, rank, online state, and equipped item icons (artwork pack or built-in fallbacks; no 3D mesh render).
- **Detail & actions:** clicking a filled card opens a read-only view that reuses the console presentation: rank, guild, prestige, and Crowns/Energy; the 12-slot gear grid with client slot icons for empty and locked slots, level/heat bars, and Bound; its own Battle Sprite section below the grid with the client appetite pill bar, harness and chosen perk as pet-gear tiles, and each ability's single upgrade path and ultimate choices with their client icons; saved loadouts; and one searchable inventory page of item tiles (no tabs). The console's Equipment tab draws the same Sprite card under its grid. **Delete knight** requires typing the exact knight name, disconnects any active game session, deletes the knight, reissues the caller's session, and revokes other portal sessions. **Change password** requires the current password and reissues the session.
- **GM shortcut:** authenticated Game Master portal sessions see an **Admin panel** link carrying the secret URL; the admin panel still requires signing in with a separate WebUI identity.
- **Theme:** the top-bar switch and the console's preference are the same browser-local value, so a choice made in either surface applies to the other (the sign-in card itself has no theme switch).

## Admin layout, palette, and shortcuts

The sidebar groups pages by task (**Monitor**, **People**, **Economy**, **Content**, **Operations**). The top bar holds the command palette trigger, connection status, shortcut reference (`?`), and clock. At `≤ 900 px` the sidebar collapses into a focus-trapped drawer with a scrim (`Esc` closes and restores focus).

### Command palette (`Ctrl`/`⌘` + `K`)

Single combobox/listbox (`↑`/`↓`, `PageUp`/`PageDown`, `Home`/`End`, `Enter`, `Esc`) grouping:

| Group | Source | Action |
| --- | --- | --- |
| Commands | Role-allowed pages, theme/refresh/shortcuts/sign-out | Navigate or run |
| Accounts | `accounts` (username match) | Open account detail |
| Knights | `knights-all` (knight or account match) | Open knight profile |
| Items | `items` search (`ADMINISTRATOR` only) | Open filtered catalogue |

Remote searches start at 2 characters, debounce 160 ms, abort prior requests, and ignore stale responses.

### Keyboard shortcuts

| Keys | Action |
| --- | --- |
| `Ctrl`/`⌘` + `K` | Open command palette |
| `?` | Open shortcut reference |
| `/` | Focus page search box |
| `r` | Refresh page data |
| `t` | Switch theme |
| `Esc` | Close topmost dialog or drawer |

Shortcuts are suppressed while an input, select, or content-editable element has focus.

## Overview and server identity

Overview shows live server metrics, scene/monster summaries, and the **Server identity** card (`VIEWER` permission, `401` when signed out, `Cache-Control: no-store`, `HEAD` supported):

- Displays the selectable `modulus#exponent` public key from `data/keys/public.txt` (tooltip shows its SHA-256 fingerprint) with a **Copy key** button.
- Verifies `pairMatches` against the private signing key; warns if `public.txt` was replaced out of sync and copies the key derived from the active private key. To rotate keys, stop the server, delete `data/keys/private.pk8` and `data/keys/public.txt`, restart, and update clients.
- Never exposes the private key, its path, or the reverse-proxy secret — only `keyStored`. Missing or malformed files return `available: false` with a reason and re-check on refresh.

## Terminal surface (Logs and Console)

Logs and Console share `assets/components/log-stream.js`, rendering a themed monospaced terminal (`time · level · thread · message`) with severity colour in the level column, midnight day dividers, and non-selectable gutter columns so dragging copies only message text.

| Keys | Action |
| --- | --- |
| `Ctrl`/`⌘` + `F` | Focus output search |
| `Ctrl`/`⌘` + `L` | Clear visible output (reversible via **Restore**) |
| `Ctrl`/`⌘` + `Shift` + `C` | Copy selected text |
| `End` / `Home` | Resume tailing newest / jump to oldest |
| `p` | Pause or resume visible stream |
| `Esc` | Leave output pane |

- **Logs:** filters by search (120 ms debounce), severity with per-level counts, and **Period** (`All time`, `Last 5 minutes`, `Last hour`, `Last 24 hours`; unparseable timestamps remain visible). **More** offers *Show raw lines* (verbatim `data/logs/latest.log`), *No wrapping*, *Clear the pane*, *Load last 500 from file*, and *Copy/Export* (includes active filters, capacity, dropped, and cleared counts). **Pause** freezes the viewport while polling continues and counts queued arrivals (`N new`); failed reads back off until the next success. All Logs controls round-trip in the URL hash (`#logs?severity=...&search=...&period=...&raw=1&wrap=0`).
- **Console (`ADMINISTRATOR` only):** exposes a bounded typed subset (`help`, `status`, `players`, `scenes`, `accounts`, `start`, `stop`, `restart`, `kick <session-id>`, `shutdown`) through a `tortodrone$` prompt (`Enter` submit, `Tab` completes commands and live `kick` session IDs, `↑`/`↓` history, `Ctrl`/`⌘` + `R` reverse history search, `Esc` clear, `Ctrl`/`⌘` + `C` cancel). Long answers (> 24 lines) fold in view while exporting in full; structured answers align as key/value pairs; **More → Show** switches `Answers` (default), `Server log`, or `Both`. Console state is browser-local and not persisted in the URL.

## Pages and workflows

### Knights
The profile's **Battle Sprites** tab is the console's own roster editor. Each card shows the client heat bar, deployment state and per-skill ranks, with **Equip**, **Edit** and **Add Battle Sprite** actions for `ADMINISTRATOR`. The editor stages the level, all nine upgrade ranks, each skill's ultimate, the selected trait and the harness in one draft, derives the point budget and ultimate gates from the server's own tables, and updates the draft live; the server re-checks the point budget, ultimate levels, harness damage compatibility and ownership in one transaction before writing. Choosing a trait grants it to that sprite, and the audit event records the level, spent points, trait and harness. **Add Battle Sprite** offers only catalogue sprites the knight does not already own.

### Uplink News
Visual banner editor for the single 570×300 promo slot, advanced YAML editor, and server **Image library** grid showing dimensions, size, and which pack uses each image. Banner **Link URL** requires `https://` (or `http://` for internal hosts) and blocks invalid publishes naming the offending pack. The same page edits the **Welcome** notice: the one-time chat message and the icon beside the Uplink "For You Today" row (stock `ui/minimap/` artwork or none, defaulting to the client's own `newconversation.png`). Both settings are stored in the active server configuration file and apply after a restart.

### Audit Trail
Filters by outcome and **Period** (`All time`, `Last hour`, `Last 24 hours`, `Last 7 days`). Pages backward 500 rows at a time via cursor (`WebIdentityStore.audit(before)`) with **Older events** until exhausted. **Pause** halts only the 10-second automatic poll (`poll()`); manual Refresh, post-write refreshes, and Older events still read.

### Player Mail
Three compose modes — windowed **Campaign**, **Direct** mail, and **Welcome** letter — with templates, **In-game** / **Plain text** live previews (including `%uplink:~` prefixes and trim notices), and `n / limit` counters:

- **Window presets** (*Start now*, *Start in 1 hour*, *Start tomorrow*) fill fields without saving. Campaigns have no draft state; saving a window overlapping `now` asks extra confirmation, and *Duplicate* clears the window.
- **Proof read:** *Send a copy to me* works in all modes and strips crowns, energy, and gifts.
- **Direct batches:** filterable knight picker (*Online only*, *Game masters*, *Select all shown* vs *Select all N matching*), per-recipient progress (`Sending 8 of 200…`) with **Stop**, **Retry refused**, and **Resume remaining** without double-sending, plus a clearable browser-local receipt log.
- **Delivery tracking:** *Inspect recipients* reads `mail-deliveries` and diffs by unique knight name (`global_knight_names`) against the knight roster to show **Show not yet delivered (N)** with export.

### Preferences and Session
- **Preferences (browser-local, never sent to server):** Theme (`Tortodrone` default or `Catppuccin`, applied before first paint and shared with the player portal on the same origin), Motion (`Reduce`), Header clock format, default Rows per page (`15/30/60/120` for new tables), and Refresh frequency multiplier. Destructive confirmations cannot be disabled. **Copy diagnostics** copies version, role, session expiry, preferences, UA, and viewport.
- **WebUI Access (Operations):** displays read-only session facts (identity, role, expiry countdown, cookie flags, request checks, rate limits, audit guarantee) plus WebUI account management.

## Tables, deep links, and exports

All record lists share `DataTable` (`assets/components/table.js`):

- **Search, filters, and deep links:** debounced multi-field search (`Esc` clears), per-table filters, and URL hash round-tripping (`address: true`, preserving non-table params like `?tab=`, `?offer=`, `?campaign=`). Explicit URL params override stored per-table state; named records scroll into view on cold load or report if missing.
- **Sorting, paging, selection:** declared default sort order, triangle direction indicator on sorted header + mobile sort control, polite live-region pagination, per-table remembered page size, and checkbox selection with indeterminate select-all and bulk actions.
- **Export:** CSV/JSON of all filtered rows (not just the visible page), with proper CSV quoting and spreadsheet formula neutralization. The 24-tile **Content Catalogue** also provides an abortable CSV walk (up to 1,000 rows, reporting actual vs total count) and an **As a table** toggle.

## Feedback, safety, and transport guarantees

- **Toasts & states:** success toasts expire in 6 s, error toasts in 12 s (`alert`, max 4, pause on hover/focus, `Esc` dismisses). Long reads render `aria-busy` skeletons; failed reads show retry controls; shared empty states explain why and offer reset actions where applicable.
- **Dirty drafts & conflicts:** unsaved editors confirm before navigation/sign-out; revision conflicts preserve the draft and instruct reloading. Lost network replies warn that the write may have succeeded and ask the operator to reopen the record before retrying.
- **Destructive actions:** `danger` styling is reserved for irreversible actions (stopping the listener, kicking sessions, cancelling promotions/auctions, deleting records, granting GM) — never routine settlement. Confirmations name the deed on the submit button and focus **Cancel** by default.
- **Conditional controls:** contextually unavailable controls stay focusable via `aria-disabled` + `aria-describedby` explaining the concrete blocker (native `disabled` is kept only for `<option>`, in-flight `aria-busy` buttons, and pager bounds).
- **Timezones & expiry:** table/dialog timestamps include timezone (`GMT±X`); terminal gutters show `HH:MM:SS`. Sessions warn once at 5 minutes remaining before the 30-minute idle timeout.

## Responsive behaviour and accessibility

| Width | Behaviour |
| --- | --- |
| `≥ 1323 px` | Content fills the workspace; the six metric tiles stay on one row |
| `901–1322 px` | Fixed sidebar; two-column sections; the metric strip reads 3 + 3 |
| `≤ 1000 px` | Search trigger drops the `Ctrl K` keycap hint |
| `≤ 900 px` | Sidebar becomes an `inert`-backed drawer; tables render as `data-label` cards with 36 px action targets |
| `≤ 600 px` | The metric strip reads 2 + 2 + 2 |
| `360 px` | Minimum supported width with zero horizontal overflow |

- **Landmarks & ARIA:** banner, navigation, main, one `h1` per page, polite navigation live region, combobox/listbox palette (`aria-activedescendant`), tabbed regions (`aria-controls`/`role="tabpanel"`), captioned tables with `scope="col"` and `aria-sort`.
- **Focus & contrast:** visible `:focus-visible` indicators in both themes (three elements intentionally delegate focus rings: page `h1`, palette input frame, console prompt border); mobile card headers reveal via `:focus-within`; dialogs trap focus. Both themes meet AA contrast, `--line-data` meets 3:1 row-boundary contrast, and `prefers-reduced-motion` is respected.
- **Touch targets & charts:** coarse pointers expand interactive controls and drawer links to 44 px (`a.link` prose links keep 24 px WCAG 2.5.8 floor). Charts are keyboard-navigable (`←`/`→`/`Home`/`End`) with polite readout only during keyboard inspection.

## Frontend structure and caching

| Path | Responsibility |
| --- | --- |
| `webui/index.html`, `assets/portal/{app,characters,api}.js`, `assets/css/portal.css` | Player portal shell, auth, character cards, read-only detail |
| `assets/{prefs,preferences}.js`, `assets/components/{artwork,symbols,toast}.js`, `assets/css/{tokens,base}.css`, `assets/{fonts,game}/` | Shared preferences, design tokens, icons/artwork, shared components (`/assets/`) |
| `admin/app/index.html`, `admin/app/assets/{app,router,api}.js` | Admin shell, hash routing, typed API/CSRF/abort layer (`/admin/<secret>/`) |
| `admin/app/assets/pages/*.js` | Page controllers (`mount(ctx)` → `{node, refresh, dispose, navigate, interval}`) |
| `admin/app/assets/components/{table,palette,states,export,dialog,log-stream}.js` | Shared admin UI components |
| `assets/css/{layout,components,pages}.css` | Admin layout, component, and page stylesheets |

Conventions: pages mount once and update nodes in place during `refresh()`; DOM construction uses `el()`/`setAttribute` (never `innerHTML` with server data); pure helpers stay DOM-free for `node:test`; declare `const`/`let` bindings before first use inside `mount()`.

**Caching and compression:** text assets > 1 KiB are gzip-compressed with encoding-specific ETags (`…-gzip`), `Vary: Accept-Encoding`, and `Cache-Control: must-revalidate` (returning `304` when unchanged). Content-hashed artwork under `assets/game/icons/<hash>` is served with `max-age=31536000, immutable`, and item images load with `loading="lazy"` and `decoding="async"`. Admin-only JS modules are served only under `/admin/<secret>/assets/`.

## Endpoint coverage

`src/test/webui/routes-test.mjs` parses `AdminService.java`, `AdminHandler.java`, and `AdminConsole.java` and fails if any server admin route is unreferenced by the WebUI:

| Route group | Pages / components |
| --- | --- |
| `status`, `logs`, `metrics`, `identity` | Overview, Logs, Players, connection strip |
| `accounts`, `account-*`, `knights`, `knights-all` | Accounts, Knights |
| `knight`, `knight-state`, `knight-view`, `knight-delete`, `knight-progress`, `knight-currency`, `sprite`, `sprite-equip`, `sprite-create` | Knight profile, progression, currency, Battle Sprite roster |
| `items`, `item`, `item-definitions`, `accessories`, `item-preview`, `item-grant`, `item-quantity`, `item-accessory`, `item-modifiers`, `equipment` | Catalogue, item picker, gear & inventory editors |
| `depot`, `depot-save`, `promotion-*` | Supply Depot |
| `auctions`, `auction-*`, `deliveries` | Auction House |
| `mail`, `mail-*` | Player Mail |
| `news`, `news-*`, `welcome`, `welcome-save`, `content`, `catalogue` | Uplink News (banner and welcome notice), Content Catalogue |
| `webui-users`, `webui-user-*`, `audit` | WebUI Access, Audit Trail |
| `console`, `start`, `stop`, `restart`, `shutdown`, `kick` | Console, Overview lifecycle strip |
| `setup`, `login`, `logout`, `session` | First-run setup and sign-in shell |

The player portal uses `/api/` in `PlayerApi.java` (`session`, `register`, `login`, `logout`, `password`, `characters`, `character`, `character-delete`), strictly scoped server-side to the authenticated player's account.

## Icons and artwork

Client icons and UI glyphs are prepared automatically on first start ([Operations](operations.md#first-start-webui-images)) or overlaid at build time via `local/webui-assets-optimized` / `-PwebuiAssets=<path>`. `assets/components/symbols.js` prefers exported native symbols (`nav-*`, `slot-*`, `brand`), tinting them via CSS currentColor for both themes, and falls back to source-owned SVG outlines when a symbol is absent. Running with `--skip-client-assets` or no game install is fully supported: missing glyphs degrade cleanly to text labels while keeping full navigation intact.

## Verification

```sh
node --test src/test/webui/*-test.mjs
node src/test/webui/assets-check.mjs dist/webui
node --check webui/assets/portal/app.js
./gradlew testUnit -PunitTests=WebUiTest,WebAdminServiceTest,WebIdentityStoreTest
./gradlew integrationWebUi integrationConsole
```

See [Development](development.md#webui-verification) for browser fixture regressions (`acceptance.js`, `refinements.js`, `shell.js`, `icons.js`) and asset optimization.
