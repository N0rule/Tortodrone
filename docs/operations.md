# Operating Tortodrone

Operator reference for the **current implementation**. See [README](../README.md) for quick-start setup, [WebUI](webui.md) for browser workflows, and [Content](content.md) for maps and catalogues.

## Deployment and lifecycle

Install **JDK 25**, then run `./tortodrone.sh` (`tortodrone.cmd` on Windows) beside `config/`, `content/`, `plugins/`, and `webui/`; the launcher starts `tortodrone.jar` with `-XX:+UseZGC`. All durable game, account, and WebUI state lives in PostgreSQL; by default the server runs and manages that PostgreSQL itself under `data/postgres/`, so no database installation is required. **`data/` beside the JAR** also holds server keys, logs, the server lease, and the proxy key, regardless of the working directory. `./gradlew build` assembles `dist/tortodrone.jar` and `dist/{config,content,plugins,webui}/` (override with `-PdeploymentOutput` or `TORTODRONE_DEPLOYMENT`).

Tortodrone creates and owns its PostgreSQL schema on first start; it never imports or migrates pre-PostgreSQL SQLite files. Startup prints the ASCII banner and `Starting Tortodrone server version <server> | Tested client version <client>`.

- **Headless only:** `--nogui` is accepted; `--gui` is rejected. There is no separate admin JAR.
- **GC tuning:** the parsed content catalogue stays resident. Start through the bundled `tortodrone.sh` / `tortodrone.cmd`, which select `-XX:+UseZGC` (JDK 25 generational ZGC): the default G1 mixed collections can pause every scene for 80 to 300 ms, which the client shows as brief rubber-banding. If you launch the JAR yourself, pass the same flag. If ZGC is unavailable on the host, `-XX:MaxGCPauseMillis=20` reduces but does not remove the tail. Startup logs the running collector and warns when it is not ZGC or Shenandoah; check pauses with `-Xlog:gc` if stalls remain.
- **Alternate config:** `--config path/to/server.yml` selects settings without moving `data/`. Restart to apply changes.
- **Shared HTTP listener:** `webui/content_url-port` (default `8080`; legacy `news-port` still accepted if consistent) serves the player portal (`/`), public News (`/news/`), and secret-path administration (`/admin/<secret>/`). `/admin`, `/admin/`, and wrong secrets return the same plain 404 without redirecting.
- **Stop vs. shutdown:** with WebUI enabled, `stop` stops only the game listener while keeping HTTP and the local console running (`start`/`restart` bring the listener back); `shutdown` (with confirmation) ends the process. With WebUI disabled, terminal `stop` ends the process.

Edit `config/server.yml` while stopped:

```yaml
storage-mode: local
# Only read when storage-mode is external:
storage-url: jdbc:postgresql://127.0.0.1:5432/tortodrone
storage-username: tortodrone
storage-password: change-me
storage-schema: tortodrone
storage-connections: 8
server-ip: 0.0.0.0
server-port: 47624
webui/content_url-port: 8080
webui-enabled: true
webui-public-url: 0.0.0.0
webui-tls-mode: http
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
welcome-message: Welcome to Tortodrone!
login-focus-icon: ui/minimap/newconversation.png
```

Bounds: `max-clients` `1–1024`, `party-max-players` `1–64`, `scene-tick-millis` `10–1000`, `scene-max-active` `1–4096`, `scene-max-shot-actors` `1–8192`, `scene-max-alive-monsters` `1–1024`, `scene-max-engaged-monsters` `1–scene-max-alive-monsters`, `party-reconnect-grace-seconds` `0–86400`, `log-mode` `normal|debug`, `log-max-mib` `1–1024`, `log-retention` `1–100`, `welcome-message` up to 256 printable characters (`""` disables), `login-focus-icon` one of the stock `ui/minimap/` icons (newconversation, objective, questfinish, queststart, treasure, sprite; `""` hides it), `storage-mode` `local|external`, `storage-connections` `2–64`, `storage-schema` matching `[a-z][a-z0-9_]{0,62}`. Unrecognized settings are refused. `TORTODRONE_STORAGE_URL`, `TORTODRONE_STORAGE_USERNAME`, `TORTODRONE_STORAGE_PASSWORD`, and `TORTODRONE_STORAGE_SCHEMA` override the YAML values for container/service hosting; setting `TORTODRONE_STORAGE_URL` (or `-Dtortodrone.storage.url`) always selects external mode. Logs rotate under `data/logs/latest.log`.

Only one server may run per schema: startup takes a PostgreSQL advisory lock and refuses a second process with "Another server already uses PostgreSQL schema …". During startup the schema is created or verified under an advisory lock inside one transaction.

## Storage

`storage-mode` selects where durable state lives:

- **`local` (default):** the server extracts the PostgreSQL 17 binaries bundled in the JAR into `data/postgres/binaries/`, initializes the cluster at `data/postgres/cluster/` on first start, starts it on a free loopback port, and provisions its own role, database, and schema. Nothing is downloaded at runtime. A run killed without a clean stop is repaired on the next start (the orphaned postmaster is stopped and a stale lock is cleared); the server log is `data/logs/postgres.log`. Treat `data/postgres/` as durable state: it holds the database.
- **`external`:** the server connects to `storage-url` with `storage-username`/`storage-password` and owns only `storage-schema`. The role must be able to create that schema on first start. Use this for a shared PostgreSQL, managed service, or container deployment; `TORTODRONE_STORAGE_*` environment variables keep credentials out of the file.

Local mode needs no `storage-url` or passwords; any `storage-*` target in the file is ignored while `storage-mode: local`. A config file written for older releases that contains only `storage-url` and no `storage-mode` keeps using that external server.

## First-start WebUI images

When WebUI is enabled, startup prepares missing game artwork **before opening HTTP or game listeners**:

- Searches standard Linux Steam paths (including Flatpak), Windows Steam paths, and Steam `libraryfolders.vdf` libraries. Override with `--client "/path/to/Spiral Knights"`.
- If none is found, an interactive terminal prompts for the client folder (blank remembers a skip; a later `--client` retries). Non-interactive/service launches never block — pass `--client` or `--skip-client-assets`.
- Uses the bundled source exporter and **JDK 25 `javac`** in a bounded child process against the read-only client without opening a window or touching user preferences. No Python or Node runtime is needed.
- Matches client artwork APIs by checked signatures rather than obfuscated names; missing or ambiguous matches stop extraction and keep existing artwork or built-in fallbacks.
- Artwork extraction never modifies `content/` or adds playable items/maps.

The sole persistent artwork directory is `webui/assets/game/` (preserved across frontend rebuilds; regenerable if deleted; no duplicate cache in `data/`). Old `data/client-artwork/` directories are unused and can be deleted while stopped. Extracted artwork is original game content and must not be committed or redistributed without rights. Map `.dat` files are not client artwork; see [Crash Site playtest](content.md#local-crash-site-playtest).

## Secure WebUI setup

Defaults bind `webui-tls-mode: http` and `webui-public-url: 0.0.0.0` on port `8080`. Set `webui-enabled: false` to disable the portal and admin panel (public `/news/` stays active).

### Secret admin path and first-run setup

Administration is served under `/admin/<secret>/`, where `<secret>` is a per-installation 192-bit URL-safe value stored in the deployment schema (`settings` table), like the WebUI identities and audit trail. It is printed **only** on the local server console — on startup while setup is pending, and via bare `webui` afterwards — never to log files, log streams, audit records, or unauthenticated responses. Treat console scrollback as sensitive.

On a fresh deployment, open the printed admin URL to create the first administrator using a username, an 8–128 character password, and the 8-digit one-time console setup code:

- Ten wrong setup codes lock setup until restart (per-minute rate limits also apply).
- Creating the first administrator signs in and permanently closes public admin setup; revoking all accounts does not reopen it (use console recovery).
- Additional WebUI accounts (`VIEWER`, `MODERATOR`, `ADMINISTRATOR`) are managed under **WebUI access**, which prevents deleting or demoting the last administrator.

### Direct HTTP mode (trusted local/LAN)

```yaml
server-ip: 0.0.0.0
webui-enabled: true
webui-public-url: 0.0.0.0
webui/content_url-port: 8080
webui-tls-mode: http
```

- `webui-public-url: 0.0.0.0` enables automatic LAN-address matching (accepting the connection's concrete local IP/port, or `localhost` on loopback; arbitrary DNS hostnames are rejected). Set a concrete address (e.g. `http://192.168.1.50`) to lock to one origin.
- `http://` or `https://` may be omitted and defaults to `webui-tls-mode`; explicit schemes must match the mode.
- Direct HTTP does not encrypt credentials — use it only on trusted networks. Clear prior browser HSTS for a hostname if testing HTTP on it.

### HTTPS reverse-proxy mode

Set `webui-tls-mode: reverse-proxy` and `webui-public-url: https://admin.example.org` with a TLS proxy **on the same host** forwarding to `127.0.0.1:8080`. Startup auto-creates `data/webui-proxy.key` if missing; restrict its permissions to the service user and pass its value in `X-Tortodrone-Proxy`.

The server validates the loopback peer, proxy secret, public `Host`, `X-Forwarded-Proto: https`, and `Origin`, and rejects direct non-proxied admin requests. Public `/news/` remains reachable on `8080`.

Example nginx configuration (inside an existing TLS `server` block; the admin secret is never placed in nginx):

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

### Authentication, sessions, and audit

- **Separate identity stores:** WebUI identities live in the deployment schema's `identities`/`audit`/`settings` tables with no game-account or GM inference. Player portal accounts are normal game accounts in the same schema; portal cookies and session tables can never authorize admin routes.
- **Passwords & expiry:** WebUI passwords use salted PBKDF2-HMAC-SHA256 (600,000 iterations). Sessions expire after 30 minutes idle or 8 hours absolute and revoke on logout, identity change, or restart.
- **Cookies & CSRF:** HttpOnly SameSite cookies with session-bound CSRF tokens on every write; admin cookies scope to `/admin/<secret>/`. Reverse-proxy mode adds `Secure` and HSTS.
- **Rate limits:** per-remote-address buckets — 10/min for admin login/setup, 10/min for player login, 5/min for player registration. Behind a reverse proxy, add per-client rate limiting at the proxy because the backend sees loopback.
- **Audit trail:** privileged admin attempts and outcomes commit to the deployment schema's `audit` table before actions run; audit failure blocks the action. An attempt without an outcome indicates an interrupted operation — inspect before retrying.

See [WebUI](webui.md) for the player portal, admin pages, mail campaigns, News editor, and remote console details.

### Console recovery for WebUI accounts

Entered in the local server console (passwords are prompted, never passed as arguments):

```text
webui
webui list
webui user operator ADMINISTRATOR
webui password operator
webui revoke operator
```

`webui` prints the secret admin URL(s) locally. `webui user` and `webui password` revoke existing sessions. `webui revoke` requires exact-username confirmation and can revoke even the last administrator for lockout recovery.

## Connecting the unchanged client

Follow the [KnightLauncherCustom setup](../README.md#step-5-connect-the-game-client), or configure another launcher with:

| Key | Value |
| --- | --- |
| `game.endpoint` | `127.0.0.1` or reachable server host (`0.0.0.0` is never a client destination) |
| `game.port` | `47624` (or configured `server-port`) |
| `game.publicKey` | Complete `modulus#exponent` contents of `data/keys/public.txt` |

Set the launcher's **Content URL** to `http://<server host>:8080/` (matching `webui/content_url-port`) for Uplink News. Preserve `data/keys/` across upgrades, restart the client after launcher edits, and log in with a normal Tortodrone username/password.

The server also listens on the same `server-port` number over UDP. No launcher change is needed: the unmodified client learns the datagram port from the login bootstrap and moves its movement input and scene updates there. If UDP cannot bind or is blocked by a firewall, the server logs a warning, advertises no datagram endpoint, and keeps the game playable over TCP.

## Local administration

Run `help` or `help <command>` in the server console (see [Commands](commands.md#local-server-console) for the full table). Console commands do not require a GM login; restrict host access.

| Purpose | Example |
| --- | --- |
| Health & sessions | `status`, `players`, `session 1`, `inspect Jane` |
| Accounts & GM | `account list`, `account create Alice`, `account password Alice`, `gm Alice true` |
| Knights & progression | `knight list Alice`, `knight info Alice Jane`, `rank Jane 10 3`, `prestige Jane 5000` |
| Currency & items | `grant Jane crowns 100`, `set Jane energy 500`, `items Calibur`, `giveitem Jane 2 Weapon/Sword/Calibur` |
| Guilds (read-only) | `guild list`, `guild info Oracion`, `guild log Oracion` |
| Lifecycle & backup | `backup`, `start`, `stop`, `restart`, `shutdown` |

`status` reports heap usage, sessions/scenes, scene scheduler cadence, and outbound counters (`frames`, `bytes`, `largestFrame`, `droppedOptional`, `reliableOverflows`, `budgetDisconnects`, `peakPendingFrames`, `peakPendingBytes`). Rising `droppedOptional` with flat `reliableOverflows` indicates a slow reader; rising `budgetDisconnects` indicates sustained byte-budget overflow disconnects.

A saved GM account can use the stock client's F3 **ItemCreator** and **Actor Spawner** (server role checks still apply). Tortodrone adds no custom GM chat commands (`!` stays ordinary chat). The WebUI's Administrator-only **Console** page exposes a bounded typed subset (`help`, `status`, `players`, `scenes`, `accounts`, `start`, `stop`, `restart`, `kick <session-id>`, `shutdown`) with CSRF, confirmation, and audit; arbitrary shell/terminal commands are never exposed remotely.

## Data safety, updates, and release builds

- **Backups:** local mode keeps the whole database in `data/postgres/`. Stop the server and copy that directory (plus `config/`, `content/`, and `data/keys/`) for a complete, consistent backup; do not copy a running cluster. External mode: run console `backup` for a live `pg_dump --format=custom` snapshot of the deployment schema under `data/backups/` (or `backup path/to/file.dump`). The server keeps running; install the PostgreSQL client tools or set `TORTODRONE_PG_DUMP`. Also keep scheduled full `pg_dump` backups of the database outside the game server.
- **Schema changes:** the PostgreSQL baseline starts at schema 1 with a project marker; ordered `SchemaMigrations` entries run inside one transaction. Missing-marker, unknown, or newer schemas are refused untouched — never hand-edit saved data or regenerate keys to repair login issues. Pre-PostgreSQL SQLite data is not supported.
- **Content updates:** offline build preparation replaces recognized unmodified defaults and stops if a customized content file conflicts, printing the conflicting paths (no `content-updates/` or `.proposed` folders are generated). Validate a separate candidate with `java -cp tortodrone.jar org.tortodrone.resources.ContentManager /path/to/candidate` before swapping it in while stopped. Updating the game client does not automatically import new content.
- **Release packaging:** `./gradlew portableZip` builds the cross-platform prerelease ZIP from clean source defaults (never runtime state, keys, or extracted artwork); `./gradlew integrationPackaging` validates it. Releases bundle nineteen maps (including Crash Site 398, Rescue Camp 217/218, and the Shadow Wildwoods floors) and publish only on matching `v<VERSION>` tags via `.github/workflows/release.yml`.

## Diagnosis

Set `log-mode: debug` while stopped to inspect resource paths, protocol/scene checks, and startup warnings. Logs omit passwords, tickets, and private keys, but include usernames, IPs, paths, and item references — treat them as private.

In debug mode:
- `Client joined` logs session/account IDs, username, GM role, remote IP/port, client build, timezone, language, client-reported region (advisory preference, not GeoIP — country is `unavailable`), transport, and login duration.
- `BootstrapNotification sent; ... datagramPort=` and `Datagram transport enabled; connectionId=` confirm the UDP stream negotiated; a startup warning `UDP datagram transport unavailable` means the port was taken and the session stays on TCP.
- `Client hardware;` logs the client's advisory hardware report (OS, CPU, Java version/arch, window/desktop resolution, UI scale; GPU/RAM are not sent and show `unavailable`).

| Symptom | First check |
| --- | --- |
| No TCP connection | Listener running, `game.endpoint`/port, firewall |
| Movement stutters or `UDP datagram transport unavailable` | Allow UDP on the game port; stop any other process using that UDP port (TCP and UDP are separate, so TCP may still work) |
| Secure exchange rejected | Exact deployed `data/keys/public.txt` value in launcher |
| Login refused | Game account exists and password verified in console/WebUI |
| Knight/world load refused | Content validation and native scene bindings ([Content](content.md)) |
| Content edits not appearing | Validate content, restart, resolve build conflicts in a separate candidate |
| Startup rejects settings/schema | Restore working settings or backup; never hand-edit saved state |
| Client rendering/behavior issue | Run an isolated stock-client check ([Development](development.md)) |
