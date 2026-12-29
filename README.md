<p align="center">
  <img src="docs/images/banner.png" alt="Tortodrone" width="100%">
</p>

<h1 align="center">Tortodrone</h1>

<p align="center">
  <strong>Run your own Spiral Knights world with the unmodified official client.</strong>
</p>

<p align="center">
  <a href="https://github.com/N0rule/Tortodrone/releases"><img alt="Latest release" src="https://img.shields.io/github/v/release/N0rule/Tortodrone?include_prereleases&label=release&style=flat-square"></a>
  <a href="https://openjdk.org/"><img alt="Java 25" src="https://img.shields.io/badge/Java-25-orange?style=flat-square"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-blue?style=flat-square"></a>
</p>

Tortodrone is an independent Java 25 server for **Spiral Knights**. It hosts a persistent world for the unmodified official client, with authoritative movement and combat plus console and browser-based administration. Accounts use normal usernames and passwords only — including from a Steam-installed client, which is reported under a `steam:` alias so the client does not offer account conversion. Steam ticket authentication and guest login are not supported. Tortodrone is not affiliated with or endorsed by the owners of Spiral Knights.

> [!IMPORTANT]
> **Development status:** this is an active development release, not a complete replacement for the official server. Login, the native Ready Room, Haven, 24 bundled maps, expanded stock mission routes, many town and player systems, and guilds work. New knights complete Crash Site and travel directly to Haven. Remaining stock mission routes, guild hall scenes, PvP matchmaking, Arcade play, and some item effects are still unfinished. See [Supported scope](#supported-scope) before inviting players.

**Start here:** [Quick start](#quick-start) · [Connect the client](#step-5-connect-the-game-client) · [Play with others](#playing-with-others) · [Configuration](#configuration) · [Troubleshooting](#troubleshooting)

## Highlights

- **Unmodified client** — connect with your official installation through [KnightLauncherCustom](https://github.com/N0rule/KnightLauncherCustom); no client patches required.
- **Portable single JAR** — `tortodrone.jar` beside `config/`, `content/`, `webui/`, and `plugins/`; durable state lives in PostgreSQL, which the server runs and manages for you by default.
- **Built-in portal & WebUI** — players register accounts and inspect their knights at `/`; administrators manage accounts, knights, inventory, economy, guilds, News, and logs from the local console or the secret-path WebUI ([WebUI guide](docs/webui.md)).
- **Opening content bundled** — 24 maps ship ready to run, including Crash Site, Rescue Camp, town interiors, missions and the combat lab/PvP test arena. New knights start in Crash Site and travel directly to Haven on completion.
- **Source-available** — build, inspect, and modify the server under the project license.

## Requirements

| Requirement | Details |
| --- | --- |
| **Java** | **JDK 25** (full JDK, not a JRE — first-start WebUI artwork export uses `javac`). Any OpenJDK 25 build works. |
| **Database** | None to install. The server runs its own PostgreSQL 17 under `data/postgres/`; point `storage-mode` at an existing server only if you prefer one. |
| **Spiral Knights** | Your own official installation (client and launcher are not included). |
| **Launcher** | [KnightLauncherCustom](https://github.com/N0rule/KnightLauncherCustom) (recommended) or any launcher that overrides server address, port, and public key. |
| **Network** | TCP and UDP `47624` (game) and HTTP `8080` (player portal, WebUI, public News). |
| **Source builds** | Git and JDK 25 only (no system Gradle, Node.js, Python, or PostgreSQL required). |

Defaults: game TCP/UDP `47624`, HTTP `8080`, settings in `config/server.yml`, an automatically provisioned PostgreSQL in `data/postgres/` with schema `tortodrone`, and local keys/logs in `data/` beside the JAR.

## Quick start

This sets up a server and client on one computer. To invite others, continue with [Playing with others](#playing-with-others).

### Step 1: Install Java 25

Install a full **JDK 25** (for example [Temurin 25](https://adoptium.net/temurin/releases/?version=25)). On Windows:

```powershell
winget install EclipseAdoptium.Temurin.25.JDK
```

Open a new terminal and verify both commands report **25**:

```sh
java -version
javac -version
```

### Step 2: Download and extract

Download the latest release ZIP from the [Releases page](https://github.com/N0rule/Tortodrone/releases) and extract the **complete archive** into its own folder (do not run from inside the ZIP):

```sh
unzip Tortodrone-v<version>.zip -d tortodrone
cd tortodrone
```

The extracted folder contains ten root entries:

```text
tortodrone.jar  tortodrone.sh  tortodrone.cmd  config/  content/  webui/  plugins/  docs/  VERSION  README.md
```

License, attribution, and dependency notices live under `docs/` in release archives.

### Step 3: Start the server

Tortodrone keeps all durable state (accounts, knights, inventory, economy, WebUI identities) in PostgreSQL, and it provisions that database itself. There is nothing to install or create first: the server starts a private PostgreSQL 17 under `data/postgres/` on a loopback port and creates its schema on first start. It does not import or migrate pre-PostgreSQL SQLite files (old data is unsupported).

Start the server with the bundled launcher, which selects ZGC, Java's low-pause collector:

```sh
./tortodrone.sh
```

On Windows, run `tortodrone.cmd` beside the JAR instead. If you start `tortodrone.jar` directly, add the same flag: `java -XX:+UseZGC -jar tortodrone.jar`.

> [!TIP]
> Keep ZGC on. The default G1 collector can pause every scene for 80 to 300 ms during mixed collections, which the client shows as brief rubber-banding. The server warns at startup when it is not running a low-pause collector.

If you already run a PostgreSQL server and prefer it, set `storage-mode: external` and fill in `storage-url`, `storage-username`, `storage-password`, and `storage-schema` in `config/server.yml`. See [Operations](docs/operations.md#storage) for both modes.

The first start creates `data/`, extracts the bundled PostgreSQL binaries, initializes `data/postgres/`, and prepares the database schema. With the WebUI enabled (default), the server also prepares WebUI artwork from your installed Spiral Knights client (searching standard Steam paths automatically):

- Pass `--client "/path/to/Spiral Knights"` to pick a nonstandard installation folder (containing `code/projectx-pcode.jar` and `rsrc/`).
- Pass `--skip-client-assets` on headless hosts without the game installed; the WebUI falls back to built-in icons.

> [!NOTE]
> Keep the terminal open while running. While first-run WebUI setup is pending, startup prints the secret admin URL and a one-time setup code. Afterwards, startup logs only the player portal URL; type `webui` in the console to print the admin URL again. Type `shutdown` and confirm to stop cleanly.

### Step 4: Create a game account

In the **server console**:

```text
account create Alice
```

Follow the password prompts (there are no default accounts). Add `gm` for Game Master access:

```text
account create Alice gm
```

Type `help` for all console commands.

### Step 5: Connect the game client

Make sure the server has started once and generated `data/keys/public.txt`.

#### Option A: KnightLauncherCustom (recommended)

1. Extract `KnightLauncher.jar` from the [latest release](https://github.com/N0rule/KnightLauncherCustom/releases/latest) into your Spiral Knights folder, beside `code/` and `rsrc/`.
2. Start it with `java -jar KnightLauncher.jar` (or double-click on Windows).
3. Click **+** beside the server switcher and enter:
   - **Server name** — `Tortodrone`
   - **Server address** — `127.0.0.1` locally, or the server's LAN/public address
   - **Port** — `47624`
   - **Public key** — the complete contents of `data/keys/public.txt`, including its `#` separator
   - **Getdown URL** — leave the default (manual servers launch the installed client directly)
   - **Content URL** — `http://<server address>:8080/` (for Uplink News; match `webui/content_url-port`)
4. Select **Tortodrone** and click **Launch**.

If a private client fails to start, check `private-client.log` in the game folder.

#### Option B: Another launcher or manual setup

```properties
game.endpoint=127.0.0.1
game.port=47624
game.publicKey=<complete contents of data/keys/public.txt>
```

- Paste the full `modulus#exponent` value, not the filename. Never share `data/keys/`.
- Use `127.0.0.1` locally or a reachable LAN/public address remotely (`0.0.0.0` is a bind address, not a client destination).
- Point the launcher's Content URL at `http://<server address>:8080/` for Uplink News, and restart the client after launcher changes.

Log in with your **Tortodrone username and password** even from a Steam-installed client. A new knight enters Crash Site automatically; an existing completed knight returns to the native Ready Room.

### Step 6: Open the player portal or WebUI (optional)

Visit [http://localhost:8080/](http://localhost:8080/) for the public **player portal** (account registration, sign-in, knight inspection/deletion, password changes; GM accounts also see a link to the admin panel).

Administration lives at `/admin/<secret>/` (any wrong path returns a plain 404). Open the secret URL printed during first-run startup with its one-time setup code to create the first WebUI administrator. Afterwards, run `webui` in the console to print the secret URL again. WebUI accounts are separate from game accounts; see [Operations](docs/operations.md#secure-webui-setup) for LAN and HTTPS proxy setup.

## Playing with others

1. Keep `server-ip: 0.0.0.0` in `config/server.yml`.
2. Allow TCP and UDP `47624` through your firewall (and forward both on your router for internet play). The client sends movement and receives scene updates over UDP on the same port number; if UDP is blocked, the game stays playable over TCP. Allow TCP `8080` only if the portal, WebUI, or News must be reachable remotely.
3. Create accounts via `account create <name>`, the player portal, or the WebUI.
4. Share your reachable server address and `data/keys/public.txt` (never `data/keys/`), and have players follow [Option A](#option-a-knightlaunchercustom-recommended).
5. Restart the server after configuration edits.

> [!WARNING]
> The WebUI defaults to unencrypted HTTP on port `8080`. Use it only on a trusted network, or configure the [HTTPS reverse proxy](docs/operations.md#secure-webui-setup) before exposing administration publicly.

## Configuration

Edit `config/server.yml` (or `dist/config/server.yml` in a source build) while the server is stopped, then restart:

```yaml
storage-mode: local
# Only read when storage-mode is external:
storage-url: jdbc:postgresql://127.0.0.1:5432/tortodrone
storage-username: tortodrone
storage-password: tortodrone
storage-schema: tortodrone
storage-connections: 8

server-ip: 0.0.0.0
server-port: 47624
max-clients: 16

party-max-players: 4
startup-map: haven
scene-tick-millis: 50
scene-max-active: 256
welcome-message: Welcome to Tortodrone!
login-focus-icon: ui/minimap/newconversation.png

webui-enabled: true
webui-public-url: 0.0.0.0
webui/content_url-port: 8080
webui-tls-mode: http

log-mode: normal
log-max-mib: 10
log-retention: 5
```

| Setting | Default | Purpose |
| --- | --- | --- |
| `storage-mode` | `local` | `local` runs the bundled PostgreSQL under `data/postgres/`; `external` uses the `storage-*` settings below. `TORTODRONE_STORAGE_URL` (or `-Dtortodrone.storage.url`) always selects `external`. |
| `storage-url` | `jdbc:postgresql://127.0.0.1:5432/tortodrone` | External PostgreSQL JDBC URL; `TORTODRONE_STORAGE_URL` overrides. |
| `storage-username` | `tortodrone` | External PostgreSQL user; `TORTODRONE_STORAGE_USERNAME` overrides. |
| `storage-password` | `tortodrone` | External PostgreSQL password; `TORTODRONE_STORAGE_PASSWORD` overrides. |
| `storage-schema` | `tortodrone` | Schema owned by this deployment (`[a-z][a-z0-9_]{0,62}`); `TORTODRONE_STORAGE_SCHEMA` overrides. |
| `storage-connections` | `8` | Maximum pooled JDBC connections (`2–64`). |
| `server-ip` | `0.0.0.0` | Listener bind address (`0.0.0.0` accepts local and LAN connections). |
| `server-port` | `47624` | Game TCP port; the server also listens on the same number over UDP for movement and scene updates. |
| `max-clients` | `16` | Maximum simultaneous game clients (`1–1024`). |
| `party-max-players` | `4` | Maximum knights per party (`1–64`; server admission policy). |
| `scene-tick-millis` | `50` | Scene lane publication cadence (`10–1000`). |
| `scene-max-active` | `256` | Concurrent scene lanes (`1–4096`). |
| `scene-max-shot-actors` | `512` | Live projectile actors per scene (`1–8192`). |
| `scene-max-alive-monsters` | `64` | Live monsters per scene (`1–1024`). |
| `scene-max-engaged-monsters` | `32` | Simultaneously engaged monsters (`1–scene-max-alive-monsters`). |
| `party-reconnect-grace-seconds` | `120` | Rejoin window for a disconnected party member (`0–86400`). |
| `startup-map` | `haven` | Installed town map folder used by the startup flow. |
| `welcome-message` | `Welcome to Tortodrone!` | Shown once in chat on world entry (`""` disables). |
| `login-focus-icon` | `ui/minimap/newconversation.png` | Icon beside the Uplink "For You Today" row; a stock client image under `ui/minimap/` (`""` hides it). |
| `webui-enabled` | `true` | Enables the player portal and secret-path admin WebUI (News stays available). |
| `webui/content_url-port` | `8080` | Shared HTTP port for portal, WebUI, and public News. |
| `webui-public-url` | `0.0.0.0` | Automatic LAN address selection, or a concrete public URL. |
| `webui-tls-mode` | `http` | Direct `http` on a trusted network, or `reverse-proxy` for HTTPS. |
| `log-mode` | `normal` | `normal` or `debug`. |
| `log-max-mib` | `10` | Maximum size per rotated log file (`1–1024` MiB). |
| `log-retention` | `5` | Number of rotated log files to keep (`1–100`). |

CLI flags: `--client <dir>` (WebUI artwork source), `--skip-client-assets` (use fallback icons), `--config <file>` (alternate settings file; `data/` stays beside the JAR). Unrecognized settings are refused. See [Operations](docs/operations.md) for the full operator reference.

## Data, backups, and updates

Durable state lives in **PostgreSQL**; **`data/` beside the JAR** keeps local runtime files:

| Path | Contents |
| --- | --- |
| PostgreSQL schema | Accounts, knights, inventory, currencies, progression, economy records, WebUI identities/audit, and the secret admin path. |
| `data/postgres/` | The bundled server's cluster and extracted binaries (local mode). Back this up with the database. |
| `data/keys/` | Persistent server RSA key pair (preserve across updates; never share). |
| `data/logs/` | Rotated server logs (`latest.log`, `postgres.log`). |
| `data/backups/` | `pg_dump` snapshots written by the console `backup` command. |
| `webui/assets/game/` | Regenerable client artwork (preserved across WebUI rebuilds). |

To back up a **local** deployment, stop the server and copy `data/postgres/`, `config/`, `content/`, and `data/keys/`; the cluster must not be copied while running. For an **external** deployment, use console `backup` for a live custom-format `pg_dump` snapshot under `data/backups/` (install the PostgreSQL client tools or set `TORTODRONE_PG_DUMP`), and keep scheduled database backups.

To update: stop the server, back up the database, `config/`, and `content/`, replace the program files while keeping your existing `data/`, `config/`, customized `content/`, and `webui/assets/game/`, then restart and verify login/WebUI. Resolve any reported customized-content conflicts in a separate validated candidate.

> [!CAUTION]
> Never delete the database or regenerate keys to fix a login problem. The PostgreSQL baseline is schema 1 with a project marker; ordered migrations run inside one transaction. Missing-marker, unknown, or newer schemas are refused untouched, and pre-PostgreSQL SQLite data is unsupported.

## Run from source

Requires **Git** and **JDK 25** (no system Gradle needed):

```sh
git clone https://github.com/N0rule/Tortodrone.git
cd Tortodrone
./gradlew build
./dist/tortodrone.sh
```

On Windows, use `.\gradlew.bat build` and then `dist\tortodrone.cmd`. Later builds support `--offline` once dependencies are cached. `./gradlew build` assembles `dist/` (`tortodrone.jar`, `tortodrone.sh`, `tortodrone.cmd`, `config/`, `content/`, `webui/`, `plugins/`) without running the test suite.

Optional opening-content preflight (validates Crash Site 398, Rescue Camp 217, and route prerequisites; see the [Crash Site playtest](docs/content.md#local-crash-site-playtest) for manual gameplay acceptance):

```sh
java -cp dist/tortodrone.jar scripts/build/CheckOpeningDeployment.java dist
```

See [Development](docs/development.md) and [Contributing](CONTRIBUTING.md) for focused tests and build workflows.

## Supported scope

| Area | Status |
| --- | --- |
| **Accounts & world** | Supported: knight management, native Ready Room, authoritative movement/collision over TCP/UDP, and 24 bundled maps. |
| **Opening route** | Crash Site 398 → Haven directly on exit/floor report (rank 2-1, orientation letter + Proto Bomb, collected heat, and Haven return commit together). Rescue Camp 217/218 checkpoints and rank 1 opening cards follow their stock card/travel rules. |
| **Player systems** | Partial: persistent inventory/currencies, equipment/costumes, weapon combat, heat, battle sprites, lockboxes/prize boxes, capsules, and confetti/firework consumables. Individual item/action support varies. |
| **Town & social** | Partial: supported shops, crafting/forge, Supply Depot, Auction House, Energy Exchange, mail, chat, friends, parties, and eligible friend/party travel. |
| **Administration** | Supported: console and WebUI for accounts, knights, inventory, economy, News, monitoring, lifecycle controls, and read-only guild inspection. |
| **Missions** | Partial: 273-mission stock catalogue, mission bar, mission gate map and shared gate summaries, with expanded rank gate routes backed by bundled floors and conversation settlement (including the Shadow Beast route, Crossing the Chasm B, Laboratory Visit and Pumping Up). Locked or unavailable starts confirm silently without chat text. Shared/prestige/expansion routes, multi-wedge gate selection and shared objective counters remain incomplete. |
| **Guilds** | Partial: formation, invites, roster/ranks, record log, energy well, expansions, open-hall listing, and theme/environment settings. Guild hall scenes, hall editor, storage, and guild shop are not served yet. |
| **PvP & Arcade** | Partial: the combat lab (`test/combat_lab` 1500) is a staging map with stations, hazards and targets; its elevator reaches a scripted test arena (`test/pvp_arena` 1501) with free-for-all friendly fire and spawn pads. Teams, scoring, match lifecycle, and Lockdown classes are not implemented. The bundled Arcade remains an ordinary town scene. |

Imported definitions do not imply full gameplay or visual parity. See [Content](docs/content.md), the [item support inventory](docs/data/item-support.csv), and the [box support inventory](docs/data/box-support.csv).

## Troubleshooting

### Server and setup

| Symptom | First check |
| --- | --- |
| `java` / `javac` missing or wrong version | Install a full **JDK 25**, open a new terminal, and check `java -version` and `javac -version` (or pass `--skip-client-assets` if only `javac` is unavailable). |
| Port already in use | Stop the conflicting process or change the port in `config/server.yml`. |
| Startup asks for a client folder | Enter the folder containing `code/projectx-pcode.jar` and `rsrc/`, leave blank to skip, or pass `--skip-client-assets`. |
| Startup rejects settings or schema | Check `storage-*` settings (external mode) and that PostgreSQL is reachable; restore a working config or backup. Never hand-edit saved data to force startup. |
| Bundled PostgreSQL does not start | Check `data/logs/postgres.log`; the port is chosen automatically. A killed server is recovered on the next start. |
| Startup refuses "Another server already uses PostgreSQL schema" | Stop the other Tortodrone process using that schema, or pick a different `storage-schema`. |
| WebUI does not load or setup code missing | Verify `webui-enabled: true`; open `http://localhost:8080/` for the portal, or run `webui` in the console for the secret admin URL. Setup codes print on startup while setup is pending (restarting generates a new code). |
| Content edits not appearing | Validate content and restart; resolve customized conflicts in a separate candidate ([Content](docs/content.md)). |

### Client connection

| Symptom | First check |
| --- | --- |
| Client cannot connect | Confirm the server is running, launcher address/port match, and TCP `47624` is open. |
| Secure exchange rejected | Public key must be the exact contents of `data/keys/public.txt`, including `#`. |
| Client closes immediately | Check `private-client.log` in the Spiral Knights folder. |
| Login refused | Use a Tortodrone account (not Steam/official or WebUI credentials) and verify the password. |

Logs live in `data/logs/latest.log` (set `log-mode: debug` while stopped for detail). See [Operations](docs/operations.md#diagnosis) for more.

## Documentation

| Guide | Use it for |
| --- | --- |
| [Operations](docs/operations.md) | Hosting, WebUI security, backups, updates, and diagnostics |
| [WebUI](docs/webui.md) | Player portal, admin pages, shortcuts, tables, and accessibility |
| [Commands](docs/commands.md) | Player/GM slash commands and local server console commands |
| [Content](docs/content.md) | Maps, items, missions, economy, boxes, and opening playtest |
| [Enemy roster](docs/enemies.md) | Stock monster families, generated catalogue, and AI scheduling |
| [Map pipeline](docs/MAP-PIPELINE.md) | Map compilation, exact collision, and scaling |
| [Development](docs/development.md) | Focused tests, graphical verification, and packaging |
| [Tools](scripts/README.md) | Importers, exporters, and compatibility probes |
| [Architecture](docs/architecture.md) | Module graph, identity, storage, protocol, and simulation invariants |
| [Licensing and provenance](docs/provenance.md) | Project license and third-party content rights |
| [Contributing](CONTRIBUTING.md) | Contribution rules and verification expectations |

## Project layout

```text
modules/              server implementation (six dependency-checked subprojects)
webui/                player portal and admin WebUI sources, copied into the deployment's webui/
content/              maintained YAML/JSON definitions and bundled maps
config/               default server configuration template
scripts/              import, inspection, and compatibility tools
map-sources/          local map exports (only README and example tracked)
src/main/resources/   runtime seeds and redistribution notices
src/test/             standalone regression programs and WebUI tests
docs/                 operator guides and technical references
gradle/               pinned wrapper and dependency verification
```

## AI assistance

Tortodrone is developed with heavy AI assistance. Every code, content, and documentation change is reviewed, tested, and revised by the developer, who takes responsibility for the final result.

## License

Original Tortodrone code and documentation are licensed under [PolyForm Noncommercial 1.0.0](LICENSE): noncommercial use and modification are permitted under its terms, and redistributed copies must retain the [N0rule/Tortodrone attribution notice](NOTICE). This is source-available, not OSI open source.

Spiral Knights, its original content, third-party dependencies, bundled scene data, and extracted artwork retain their own rights. See [licensing and third-party content](docs/provenance.md), the [dependency notices](src/main/resources/THIRD-PARTY.md), and [contribution rules](CONTRIBUTING.md).
