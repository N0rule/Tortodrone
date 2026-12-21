# Operating Tortodrone

This is the operator reference for the **current implementation**, not a promise of full vanilla functionality. See [README](../README.md) for a quick start and [Content](content.md) for maps and catalogs.

## Deployment and lifecycle

Install JDK 25 and run `java -jar tortodrone.jar`. Create player accounts with `account create Alice` in its console or through the WebUI. Deploy the single JAR beside `config/`, `content/`, `plugins/` and `webui/`. Server settings live in `config/server.yml`. Persistent state stays in **`data/` beside the JAR**, regardless of the current working directory. `./gradlew build` produces `dist/tortodrone.jar` and `dist/{config,content,plugins,webui}/` (override with `-PdeploymentOutput` or `TORTODRONE_DEPLOYMENT`); there is no separate admin application. The local console prints the Tortodrone ASCII banner at startup, followed by the log line `Starting Tortodrone server version <server> | Tested client version <client>` so operators can see which stock client build this release was verified against.

- Hosting is always headless; `--nogui` remains accepted and `--gui` is rejected.
- The parsed content catalogue stays resident, so the JVM may grow and collect a large heap. If players report brief rubber-banding while the host is otherwise idle, log GC pauses with `-Xlog:gc`; a multi-hundred-millisecond collection appears as one scene tick tail. Give the JVM a low-pause collector when CPU and memory allow, for example `java -XX:+UseZGC -jar tortodrone.jar`, or cap G1 pauses with `-XX:MaxGCPauseMillis=50`. G1 mixed pauses measured 80–300 ms during a tutorial run.
- `--config path/to/server.yml` selects settings without moving `data/`. Restart the process to apply settings changes.
- One shared HTTP listener uses `webui/content_url-port` (8080 by default; legacy `news-port` is still accepted). `/` serves the public player portal and `/news/` is always public; administration (`/admin/<secret>/` and `/admin/<secret>/api/`) exists only when enabled. `/admin/`, `/admin` and any wrong secret return the same plain 404 without a redirect.
- With WebUI enabled, stopping the game listener disconnects its clients but keeps HTTP available for restart. Full process shutdown is a separate confirmed WebUI action. With WebUI disabled, terminal `stop` ends the process.
- The server console remains available while the game listener is stopped. Use `start` or `restart` for the listener, and `shutdown` plus confirmation to end the process. WebUI recovery commands work in either listener state.

Edit `config/server.yml` while stopped:

```yaml
server-ip: 0.0.0.0
server-port: 47624
webui/content_url-port: 8080
webui-enabled: true
webui-public-url: 0.0.0.0
webui-tls-mode: http
max-clients: 16
party-max-players: 4
log-mode: normal
log-max-mib: 10
log-retention: 5
startup-map: haven
welcome-message: Welcome to Tortodrone!
```

`max-clients` accepts 1–1024; `party-max-players` accepts 1–64; `log-mode` accepts `normal` or `debug`; `log-max-mib` accepts 1–1024; `log-retention` accepts 1–100 rotated files; `welcome-message` accepts up to 256 characters without control characters and is shown once in chat after a knight enters the world (set `""` to disable). Config file options not recognized by the current server are refused. Runtime logs are in `data/logs/latest.log` with size-based rotation.

## First-start WebUI images

With WebUI enabled, startup prepares missing artwork **before opening HTTP or
game listeners**. It searches standard Linux Steam directories (including Flatpak)
and Windows Steam locations, then the additional libraries in Steam's
`libraryfolders.vdf`. A nonstandard installation can be selected with
`--client "/path/to/Spiral Knights"`; on Windows, for example,
`--client "D:\SteamLibrary\steamapps\common\Spiral Knights"`.

If nothing is found, an interactive terminal asks for the client installation
folder. Blank input remembers a skip; a later `--client` retries. A service or
redirected terminal never waits for input or consumes console commands: pass
`--client` explicitly, or `--skip-client-assets` to bypass discovery. Missing
resources/export failures keep fallback icons and allow normal server startup.

Extraction uses the bundled source exporter and the user's **JDK 25 including
javac**, with temporary home/preferences/output, software image processing and
a bounded child process. It reads the installed client's resources without
changing the installation or launching its game window. No Python/Node runtime
is needed. `--skip-client-assets` also avoids the one-time work on server hosts
without a client. WebUI-disabled hosting does not prepare artwork.

Preparation reports compilation, extraction and validation phases. Extraction
shows a measured percentage of completed item/Sprite/UI jobs on one updating
terminal line (ten-percent milestones in redirected logs); this is work progress,
not an estimate of remaining time. Suitable
artwork API operations are selected by unique checked signatures and generic
types, not obfuscated method names. Missing or ambiguous matches stop extraction
and preserve existing artwork/fallbacks rather than guessing. This tolerates
harmless method renaming, not arbitrary class, resource, protocol or semantic
changes; genuine client compatibility changes still require verification.

Artwork discovery is independent of the supported gameplay catalog. Extra client
item/Sprite icons may appear in the artwork manifest, but cannot add weapons,
costumes or maps to `content/`, rewrite native item bindings, or change existing
item identities. New gameplay content requires an explicit reviewed import and
implementation; updating the installed client does not enable it automatically.

The only persistent image pack is `webui/assets/game/`. Frontend rebuilds preserve
it; existing valid artwork is reused without extraction. If deleted, it can be
exported again from the client. There is no separate artwork cache in `data/`.
Old `data/client-artwork/` copies are no longer used or maintained; an operator
may remove that old generated directory while stopped after checking the served
pack. Existing files are not deleted automatically. Generated artwork is original game content, not covered by
the Tortodrone license; do not commit it or add it to public releases without
redistribution rights. Map `.dat` files are not client resources and are not
supplied by this step; see [opening map setup](content.md#local-crash-site-playtest).

## Secure WebUI setup

Defaults enable the shared HTTP surface with `webui-tls-mode: http`, `webui-public-url: 0.0.0.0` and port 8080, bound to all interfaces. Set `webui-enabled: false` to disable the player portal and administration routes (News stays available). Optional `webui-tls-mode: reverse-proxy` uses an HTTPS reverse proxy **on the same host**, forwarding to that existing HTTP port. Both modes use the same listener and keep login, roles, session expiration, CSRF and Host/Origin validation. The shared port is configured once with `webui/content_url-port`; it also serves News when WebUI is disabled. In direct HTTP mode, leave the port out of `webui-public-url` and it is filled from that shared setting. Existing complete HTTP origins still work. Proxy mode uses the exact external HTTPS origin, which may have a different port from the backend listener. Conflicting legacy `news-port` and shared-port values are rejected rather than opening another listener.

The administration panel lives under a per-installation secret prefix, `/admin/<secret>/`. The secret is a 192-bit URL-safe `SecureRandom` value generated when WebUI storage is first created (or when an existing installation's WebUI database is upgraded to schema 2, which first backs up `data/webui.sqlite` to `data/webui.sqlite.v1.bak` with private permissions). It is stored in `data/webui.sqlite` and stays unchanged across restarts and before setup finishes; it is replaced only when `data/webui.sqlite` is removed as part of a fresh start. The admin cookie is scoped to that prefix. The secret is printed only on the local server console: while first-run setup is pending startup logs the full admin URL(s), and afterwards bare `webui` (or `/webui`) in the console prints it again. It is never written to log files, the log stream, the audit trail or unauthenticated responses. Because the secret is in the console only, treat console access and the console scrollback as sensitive like other recovery output.

When WebUI is enabled on a fresh deployment, opening the printed admin URL shows **Create your administrator account**. Enter a username, an 8–128 character password twice, and the eight-digit one-time setup code printed after the startup messages in the local server console. Ten incorrect code guesses lock setup until process restart; the existing per-minute rate limit also applies. The code is never included in operational logs, WebUI log streams, static assets or unauthenticated API responses. It changes on process restart and becomes unusable after the first account commits.

Setup creates exactly one administrator, signs that account in, and permanently closes public registration. Competing setup submissions cannot create a second administrator. Existing WebUI identities show the ordinary sign-in page. Revoking every account does not reopen setup; recover access through the local console instead.

Administrators create additional accounts in **WebUI access**, where they can also reset passwords, change roles and revoke access. Account changes require the selected revision and revoke affected sessions. The WebUI refuses removal or demotion of the last administrator.

For direct local/LAN access with automatic server addresses:

```yaml
server-ip: 0.0.0.0
webui-enabled: true
webui-public-url: 0.0.0.0
webui/content_url-port: 8080
webui-tls-mode: http
```

Startup prints `WebUI Ready` with LAN addresses (loopback is a fallback when no LAN address is available); port 80 is omitted from HTTP URLs and other ports remain explicit. While first-run setup is pending, that line carries the full secret admin URL(s) plus the setup code notice in local console output only; once an administrator exists, the log line lists only the player portal URL(s).

The public address may omit `http://` or `https://`; the scheme follows `webui-tls-mode`. Explicit URLs remain supported and must match the mode.

Restart the server process and open the player portal at `http://YOUR_SERVER_IP:8080/` (for example `http://192.168.1.50:8080/`), or `http://localhost:8080/` on the server PC. Registered players use normal game credentials (`AccountStore` and the same `Passwords` transform as the game client), so an account created here can log into the client immediately and vice versa. The portal has no email field, keeps the existing 1000-account limit and password validation, and never grants Game Master rights. After sign-in players see **My characters**: one row of exactly three character cards (`CharacterStore.MAX_KNIGHTS`), unused slots shown as empty cards, stacked on narrow screens. Clicking a filled card opens a read-only view of current equipment, saved loadouts and inventory; **Delete knight** opens a dialog requiring the exact character name, rechecks ownership and exact-name confirmation on the server, disconnects an active in-game session before deletion and reissues the caller's own web session while ending other portal sessions for that account. **Change password** requires the current password and likewise reissues the caller's session while ending others. Player sessions use their own cookie name and session table and can never authorize admin routes. A GM game account sees an **Admin panel** button whose secret URL is sent only to that authenticated GM player session; the admin panel still requires its own sign-in.

Here `http://0.0.0.0` is an automatic-address configuration value, not a browser destination: Host must match the connection's concrete local IP and actual listening port; localhost is also accepted for loopback connections. Origin must match that validated Host. Arbitrary DNS hostnames are rejected in automatic mode. Set a concrete `webui-public-url`, such as `http://192.168.1.50`, if you want one fixed allowed address. No domain, certificate, proxy or proxy key is needed. HTTP does not encrypt passwords or session traffic; choose it only on a network you trust. If a browser previously received HSTS for the same hostname, use an IP address or clear that hostname's HSTS setting before testing HTTP.

For optional HTTPS proxy mode, the server creates `data/webui-proxy.key` automatically if it is missing and prints its path. Existing keys are preserved.

Protect `data/webui-proxy.key` and the proxy configuration with owner/service-only filesystem permissions; on Windows set equivalent ACLs. Copy that secret into the proxy's `X-Tortodrone-Proxy` header configuration. Do not place it in frontend assets or client configuration. The server validates the loopback peer, proxy secret, public Host, HTTPS assertion and request Origin. The proxy must overwrite incoming authentication/forwarding headers, preserve Origin, and clear unsupported forwarded headers.

Example nginx location inside an existing TLS virtual host (configure certificates and `server_name` for your domain separately). `location /` forwards the player portal, `/admin/` covers the secret administration prefix (the secret itself is never configured in nginx), and `/news/` keeps the public News path:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header Host admin.example.org;
    proxy_set_header X-Forwarded-Proto https;
    proxy_set_header X-Tortodrone-Proxy "VALUE_FROM_LOCAL_SECRET_FILE";
    proxy_set_header Forwarded "";
    proxy_set_header X-Forwarded-For "";
    proxy_set_header X-Forwarded-Host "";
    client_max_body_size 64k;
}
location /news/ {
    proxy_pass http://127.0.0.1:8080;
}
```

Then set `webui-enabled: true` and `webui-public-url: https://admin.example.org`, restart the process, visit `https://admin.example.org/` for the player portal, and open `https://admin.example.org/admin/<secret>/` for administration using the secret printed by the console. Public `/news/` remains available directly on 8080 without login; proxy mode rejects direct administrative requests. The reverse proxy is external infrastructure, not another Tortodrone listener. Deploy the generated `webui/` directory beside the server JAR; no Node runtime, CDN or client installation is needed.

WebUI identities are independent of game accounts and GM status. `VIEWER` can monitor status, sessions and logs; `MODERATOR` can also inspect accounts/knights and kick sessions; `ADMINISTRATOR` can mutate accounts/economy/content and control lifecycle. Use **WebUI access** for normal account management, or the recovery commands below from the local server console. There are no default credentials. Passwords use independently salted PBKDF2-HMAC-SHA256 with 600,000 iterations; sessions expire after 30 minutes idle or eight hours absolute and are revoked on logout, identity changes or process restart. Login and setup attempts are limited per remote address (ten per minute); player portal login (ten per minute) and player registration (five per minute) use their own separate per-address buckets, so a busy portal cannot exhaust the admin login window or vice versa. Behind a TLS proxy the peer is the loopback proxy, so add per-client limits at the proxy as well.

The browser uses HttpOnly SameSite cookies and a session-bound CSRF token, with distinct cookie names and server-side session tables for the player portal and for the secret admin prefix (the admin cookie is also scoped to `/admin/<secret>/`). A player session can never authorize an admin route. HTTPS proxy mode adds the Secure cookie flag and HSTS; direct HTTP uses separate cookie names without the Secure flag so LAN browsers can send them over HTTP. APIs enforce role, Origin, Host, size and concurrency limits. Login is limited to ten attempts per minute per remote address; HTTP request deadlines bound stalled requests. Privileged action attempts/outcomes are stored in `data/webui.sqlite`, separately from game data. A requested action without a final outcome indicates interruption and must be inspected before retrying. Audit failure prevents starting an action; the game services keep their own transactional ledgers. Do not delete either database to clear logs.

The UI includes a grouped sidebar, a `Ctrl`/`⌘`+`K` command palette that searches pages, accounts, knights and items, browser-local preferences (theme, motion, clock, rows per page, polling frequency) under **Preferences**, and per-table search, filters, sorting, row selection with bulk actions and CSV/JSON export of the filtered rows. It also includes monitoring charts, players/scenes, accounts and knights, inventory/modifiers/accessories, binding/expiry on grants, Depot offers/promotions/effective catalogue, auction escrow/deliveries, player mail campaigns (a delivery window, literal text, item gifts, crowns/energy, an optional custom sender and per-knight delivery counts), direct offline mail to one knight and an optional new-knight welcome letter with the same rewards (staff gifts carry no item timer until claimed, but the letter and any unclaimed gift are deleted with the 30-day mail retention; stock inventory expiry applies after claiming), searchable logs/export, content validation and News preview/editing, including the welcome chat message at the bottom of Uplink News (a server process restart applies it). News editing only replaces validated `news.yml`, using existing images; listener restart publishes changed pack selection. The native protocol selects a random pack, so array order is preserved without promising a rotation order. Item support remains constrained by the authoritative catalogue and services.

### Console recovery for WebUI accounts

These are commands entered in the running server console; passwords are prompted and never command arguments:

```text
webui
webui list
webui user operator ADMINISTRATOR
webui password operator
webui revoke operator
```

Bare `webui` (or `/webui`) prints the persisted secret admin URL(s) to the local console only. `webui user` creates or recovers an account with the chosen `VIEWER`, `MODERATOR` or `ADMINISTRATOR` role. `webui password` resets an existing account's password. Both revoke previous sessions. `webui revoke` requires exact username confirmation; the local console can revoke even the final administrator, so it can also recover deliberately locked-out deployments. Identity changes and their audit records commit atomically in `data/webui.sqlite`; first-run closure survives restart and account revocation.

## Connecting the unchanged client

Use the [KnightLauncherCustom setup in the README](../README.md#step-5-connect-the-game-client) for the recommended Add Server flow. For a launcher that accepts KnightLauncher's property names, set:

| Key | Value |
| --- | --- |
| `game.endpoint` | `127.0.0.1` or the reachable server host |
| `game.port` | `47624` (or your configured TCP port) |
| `game.publicKey` | Complete contents of `data/keys/public.txt` beside the deployed server JAR |

To load Uplink News, set the launcher's **Content URL** to `http://<server host>:8080/`, using your configured `webui/content_url-port` when it differs.

The public key is a hexadecimal modulus and exponent separated by `#`; paste the **value**, not a path, PEM header or private key. Preserve `data/keys/` between upgrades. `0.0.0.0` is a listener bind address, never a client destination. Use LAN addressing where appropriate; firewall/router forwarding is needed only when applicable. Restart the client after launcher changes. Use normal username/password; no Steam or guest sign-in.

## Local administration

Run `help` or `help account create` in the server terminal for exact current syntax. Terminal commands are **not** in-game slash commands, and do not require a GM login; restrict access to the host.

| Purpose | Example |
| --- | --- |
| Health and sessions | `status`, `players`, `session 1`, `inspect Jane` |
| Accounts | `account list`, `account create Alice`, `account password Alice`, `account delete Alice` |
| GM role | `gm Alice true` or `account gm Alice false` |
| Knights | `knight list Alice`, `knight info Alice Jane`, `knight delete Alice Jane` |
| Balances | `grant Jane crowns 100`, `set Jane energy 500` |
| Item lookup/grant | `items Calibur`, `items info Weapon/Sword/Calibur`, `giveitem Jane 2 Weapon/Sword/Calibur` |
| Listener / process lifecycle | `start`, `stop`, `restart`, `shutdown` (`stop` ends the listener, or the process when WebUI is disabled; `shutdown` requires confirmation) |

`status` reports heap use, session/scene counts and the downstream output counters: `frames`, `bytes`, `largestFrame`, `droppedOptional`, `reliableOverflows`, `budgetDisconnects`, `peakPendingFrames` and `peakPendingBytes`. `droppedOptional` rising while `reliableOverflows` stays flat means a client is reading slower than its scene updates; `budgetDisconnects` rising means a client stayed over its byte budget for the sustained window and was dropped so it reconnects. The counters are process-wide since startup and also appear as `output` in the WebUI status response.

Account create/password and destructive deletion require interactive password/confirmation input. Knight names are globally unique without case; different IDs identify sessions, accounts, roster slots, world actors and inventory instances. Never treat them as interchangeable.

The WebUI supports account/knight browsing and searchable inventory, item grants, quantity/removal confirmation and balance changes; equipped, starter and permanent item protections apply. **Guilds** lists every formed guild with its well, upkeep and hall access, and opens one guild's record, roster and log pages. That page is read-only: membership, ranks, the well and the record are written by the game client against the caller's stored auth revision, and there is no operator write path to invent. For headless administration, enter `help` or `help account create` in the running server console. Game accounts remain separate from WebUI accounts.

A saved GM can use the original client's F3 dashboard **ItemCreator** and **Actor Spawner** (other tools unsupported); server-side role checks still apply. Tortodrone adds no GM chat commands, so ordinary players' leading `!` stays normal chat. Do not assume local admin commands also work inside the game; item grants run through the WebUI or the server console.

## Data safety, updates and release builds

`./gradlew portableZip` packages the executable JAR with clean source-owned
configuration/content/frontend defaults and required license/attribution files,
not the existing deployment tree. Local configuration, extracted artwork,
skip decisions and temporary export directories are not release inputs.
`./gradlew integrationPackaging` validates the actual portable archive and its
content snapshot without starting a server or reading an installed client.

1. For a live database snapshot, run `backup` in the local server console; it writes a consistent `VACUUM INTO` file under `data/backups/` without stopping the server. For a full filesystem backup, stop the server first and copy the **whole `data/` tree**, including the SQLite WAL/SHM and persistent RSA keys. Also back up `config/` and the complete `content/` tree.
2. On update prepare and validate a separate content candidate; **retain your current `data/`**. The 0.42.0 baseline is schema 1 with a fixed project marker; later releases run ordered migrations after taking their own pre-upgrade backup. A database without the marker (any 0.41.x or older layout) is refused untouched — keep it as a backup and start the new baseline. Never discard unknown schema state, hand-edit a saved file to force startup, or generate replacement keys to repair a failed login.
3. Check `VERSION` and run the focused checks relevant to the release. The release workflow runs **only when a matching `v<VERSION>` tag is pushed**. In one job it runs the packaged integration gates with Java 25, then publishes **one cross-platform development prerelease ZIP**. Packaging explicitly selects the server JAR, configuration, content, WebUI and plugin placeholder, plus documentation, licenses and attribution notices. It rejects symlinks, runtime data, keys, captures and locally extracted WebUI images; build scratch files and Git bundles are not selected. The workflow does not bundle a JRE/client installation. Seventeen maps ship with the release, including original Crash Site 398, initial Rescue Camp 217 and the Shadow Wildwoods mission floors; new-knight creation needs no separate opening-map import. See [opening setup](content.md#local-crash-site-playtest) and `.github/workflows/release.yml`.

The server does not download missing content at startup or import additions after
a game-client update. Releases include the supported unified content and
configuration. Depot defaults are bundled inside the JAR; live offers and
promotions are edited in the WebUI's Supply Depot page. Offline build preparation
updates recognized unchanged defaults. A conflicting customized content file
stops preparation before any planned content replacements, prints the conflicting
paths and requires a separate validated candidate. The generated
`_internal/default-source.properties` is updater metadata, not a local
gameplay customization: it refreshes from the validated source manifest under
the same deployment lock, only after content conflict checks pass.
Preparation does not create `content-updates/` or `.proposed` files.
Old review folders are not runtime inputs
and are not deleted automatically. This safeguard concerns Tortodrone updates,
not client updates; existing supported content does not need reimporting merely
because the client added new content.

If startup reports `botulent_slicer: unknown item ID`, the deployment may contain pre-slicer native bindings alongside newer weapon YAML. Version 0.40.9 restores the known-default checksum history: with the server stopped, rebuild using `./gradlew build` (`.\gradlew.bat build` on Windows) to update unchanged defaults together. Customized conflicts require a separate candidate; do not remove the unknown-item guard or invent native bindings in YAML. Validate a reviewed candidate with `java -cp tortodrone.jar org.tortodrone.resources.ContentManager /path/to/candidate` before starting it. Keep `data/` and local configuration intact.

## Diagnosis

Set `log-mode=debug` while stopped to inspect resource paths, protocol/scene checks and startup warnings. Logs deliberately do not contain passwords/private keys but can contain usernames, IPs, paths and item references; treat them as private.

After an account authenticates and obtains its session, debug mode prints `Client joined` with session/account IDs, username, GM role at login, remote IP/port, client build, timezone, language, client-reported region, transport and login duration. Region is a preference supplied by the client; it is **not verified country information**. Country is shown as `unavailable`; no GeoIP database, DNS query or external lookup is used.

When the unchanged client sends its existing hardware report, one `Client hardware;` line records the authenticated account, client object ID, OS name/version, CPU identifier, Java version and architecture, desktop/window resolution, windowed/fullscreen mode and UI scale. Fields are bounded and escaped, tied to the authenticated account, and advisory only. The native client does not send GPU or RAM specifications here; those are shown as unavailable, and missing CPU/property values as unknown. The summary may arrive after login; clients that do not send it produce no hardware line. Normal mode emits neither summary. Passwords/transforms, installation identifiers, tickets, session tokens and raw authentication payloads remain excluded.

| Symptom | First check |
| --- | --- |
| No TCP connection | Listener, `game.endpoint`/port, firewall |
| Secure exchange rejected | Client has the exact deployed `public.txt` value |
| Login refused | Account exists; verify/reset through local manager |
| Knight/world load refused | Unified content validation and native scene bindings; see [Content](content.md) |
| Changed maps not appearing | Validate static content, then stop/restart; resolve reported build conflicts in a separate candidate |
| Startup rejects settings/schema | Restore supported settings or backup; do not hand-edit saved state to force startup |
| Client renders or responds incorrectly | Run isolated stock-client compatibility/graphical checks; see [Development](development.md) |

The server console is a local trusted surface. The WebUI exposes only typed, authorized operations; arbitrary terminal commands are never available remotely.

The Administrator-only **Console** page provides `help`, `status`, `players`, `scenes`, `accounts`, `start`, `stop`, `restart`, `kick <session-id>` and `shutdown`, alongside live operational logs. Actions require repeating the command; full shutdown also requires `SHUT DOWN PROCESS`. Commands use the existing typed services, enforce CSRF/role checks and are audited. Setup codes remain console-only and use the normal timestamp prefix.
