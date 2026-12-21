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

Tortodrone is an independent Java 25 server for **Spiral Knights**. It hosts a persistent world for the unmodified official client, with authoritative movement and combat plus both console and browser-based administration. Accounts use normal usernames and passwords, including when connecting from a Steam-installed client, which is reported under a steam alias so the stock client does not offer to convert the account. Steam account/ticket authentication and guest login are not supported. Tortodrone is not affiliated with or endorsed by the owners of Spiral Knights.

> [!IMPORTANT]
> **Development status:** this is an active development release, not a complete replacement for the official server. Login, the native Ready Room, Haven, supported interiors, many town and player systems, guilds, and one verified mission route work. New knights complete Crash Site and travel directly to Haven. The remaining stock mission routes, guild halls, PvP, Arcade play, and some item effects are still unfinished. See [Supported scope](#supported-scope) before inviting players.

**Start here:** [Quick start](#quick-start) · [Connect the client](#step-5-connect-the-game-client) · [Play with others](#playing-with-others) · [Configuration](#configuration) · [Troubleshooting](#troubleshooting)

## Highlights

- **Unmodified client** — connect with your own official installation through [KnightLauncherCustom](https://github.com/N0rule/KnightLauncherCustom). No client patches are required.
- **Portable server** — one JAR plus `config/`, `content/`, `webui/`, and `plugins/`; no external database or runtime services.
- **Built-in administration and player portal** — players register a normal game account and inspect their own knights at the public portal, while administrators manage accounts, knights, inventory, economy, and News from the terminal or the secret-path WebUI, with a searchable command palette, role-aware pages, stored browser preferences, bulk row actions, CSV/JSON export and a remote console, and inspect formed guilds, their wells and rosters ([WebUI guide](docs/webui.md)).
- **Opening content included** — new knights start in Crash Site and travel directly to Haven after completion, without the legacy Rescue Camp missions. Seventeen maps are bundled; no separate import is needed.
- **Source-available** — build, inspect, and modify the server under the project license.

## Requirements

| Requirement | Details |
| --- | --- |
| **Java** | **JDK 25**. Any OpenJDK 25 distribution works; Temurin is a convenient default, not a requirement. A full JDK is needed because first-start WebUI artwork preparation uses `javac`. |
| **Spiral Knights** | Your own official installation. The client and launcher are not included. |
| **Launcher** | [KnightLauncherCustom](https://github.com/N0rule/KnightLauncherCustom) (recommended) or another launcher that can override the server address, port, and public key. |
| **Network** | TCP `47624` for the game. HTTP `8080` for the player portal, WebUI and public News. |
| **Source builds** | Git and JDK 25. No system Gradle, Node.js, Python, or database server is required. |

Defaults: game TCP `47624`, player portal, WebUI and News HTTP `8080`, settings in `config/server.yml`, and runtime data in `data/` beside the JAR.

## Quick start

This guide sets up a working server and client on one computer. When you are ready to invite other players, continue with [Playing with others](#playing-with-others).

### Step 1: Install Java 25

Tortodrone requires a **JDK 25** — a full JDK, not just a JRE, because the first start uses `javac` to prepare WebUI artwork. Any JDK 25 build works. [Temurin](https://adoptium.net/temurin/releases/?version=25) is a good default if you do not already have one.

Windows (one option, using `winget`):

```powershell
winget install EclipseAdoptium.Temurin.25.JDK
```

You can also install OpenJDK 25 from your package manager or another vendor. On Linux and macOS, use your distribution's package manager or download a JDK 25 build from [Adoptium](https://adoptium.net/temurin/releases/?version=25).

Open a new terminal and check both commands:

```sh
java -version
javac -version
```

Both must report **25**. If they do not, fix `JAVA_HOME` or `PATH`; an older Java earlier on `PATH` is the usual cause.

### Step 2: Download and extract

Download the latest release ZIP from the [Releases page](https://github.com/N0rule/Tortodrone/releases), then extract the **complete archive** into its own folder. Do not run the server from inside the ZIP. Keep `config/`, `content/`, `webui/`, and `plugins/` beside the JAR.

On Windows, use your archive tool's **Extract All** action and open the extracted folder in PowerShell or Command Prompt.

Linux or macOS (replace `<version>` with the version you downloaded):

```sh
unzip Tortodrone-v<version>.zip -d tortodrone
cd tortodrone
```

The release folder contains:

```text
tortodrone.jar
config/
content/
webui/
plugins/
docs/
VERSION
README.md
```

License, attribution and dependency notices are kept under `docs/` in release
archives so the root stays limited to these eight entries.

### Step 3: Start the server

From the extracted folder:

```sh
java -jar tortodrone.jar
```

The first start creates `data/`. With the WebUI enabled (the default), the server also tries to prepare artwork from your installed game client, searching the standard Steam locations first.

- If the client is found automatically, no action is needed.
- If it is not found, enter the installation folder containing `code/projectx-pcode.jar` and `rsrc/`, or leave the prompt blank to skip.
- To select it explicitly:

  ```sh
  java -jar tortodrone.jar --client "/path/to/Spiral Knights"
  ```

- To skip artwork preparation entirely, for example on a headless host without the game installed:

  ```sh
  java -jar tortodrone.jar --skip-client-assets
  ```

Hosting works without a client; the WebUI falls back to built-in icons.

> [!NOTE]
> Keep the terminal open while the server is running. While first-run WebUI setup is pending, startup prints the secret admin URL and a one-time setup code. After setup, startup logs only the public player portal address; type `webui` in the console to print the admin URL again. To stop the server cleanly, type `shutdown` and confirm.

### Step 4: Create a game account

In the **server console**, enter:

```text
account create Alice
```

Follow the password prompts. There are no default game accounts. Type `help` to list the available console commands.

To create the account with Game Master access, add `gm`:

```text
account create Alice gm
```

### Step 5: Connect the game client

Use your own unmodified Spiral Knights installation. [KnightLauncherCustom](https://github.com/N0rule/KnightLauncherCustom) is a KnightLauncher fork that adds manually configured private servers and reuses the installed client, so no second game copy is downloaded.

Before connecting, make sure the server has started once and created `data/keys/public.txt`.

#### Option A: KnightLauncherCustom (recommended)

1. Download the launcher ZIP from the [latest release](https://github.com/N0rule/KnightLauncherCustom/releases/latest) and extract `KnightLauncher.jar` into your Spiral Knights folder, beside `code/` and `rsrc/`.
2. Start it from that folder with `java -jar KnightLauncher.jar` (or double-click the JAR on Windows).
3. Click **+** beside the server switcher and add a server:
   - **Server name** — `Tortodrone` (any name works).
   - **Server address** — `127.0.0.1` on the server computer; otherwise the server's reachable LAN or public address.
   - **Port** — `47624`.
   - **Public key** — the complete contents of `data/keys/public.txt`, including its `#` separator.
   - **Getdown URL** — leave the default; manually added servers start the installed client directly, without Getdown.
   - **Content URL** — `http://<server address>:8080/` so Uplink News loads from Tortodrone. Change `8080` if you changed `webui/content_url-port`.
4. Select **Tortodrone** in the server switcher and click **Launch**.

Connection and platform settings are saved per server, so you can switch back to Official without re-entering anything. If a private client fails to start, see `private-client.log` in the game folder.

#### Option B: Another launcher or manual setup

If you use a different launcher that can override the client's server settings, set:

```properties
game.endpoint=127.0.0.1
game.port=47624
game.publicKey=<complete contents of data/keys/public.txt>
```

- Paste the **entire public value**, including its `#` separator — not the filename.
- Use `127.0.0.1` when the client runs on the server computer. For another computer, use the server's reachable LAN or public address. `0.0.0.0` is a bind address, not a client destination.
- Point the launcher's Content URL at `http://<server address>:8080/` to load Tortodrone's Uplink News.
- Never share the `data/keys/` directory. It contains the matching private key.
- Restart the client after changing launcher settings.

Log in with the **Tortodrone username and password** created in Step 4, even if your client is installed through Steam or has the Steam API initialized. Your Steam or official-server account does not automatically become a Tortodrone account; Steam tickets and saved session credentials are not supported. A new knight enters Crash Site automatically. An existing completed knight returns to the native Ready Room, where **Return to Game** uses its saved destination.

### Step 6: Open the player portal or WebUI (optional)

On the server computer, visit [http://localhost:8080/](http://localhost:8080/) for the public **player portal**. Players register a normal game account (usable in the client right away), sign in, inspect and delete their own knights, and change their password. Game Master accounts also see an **Admin panel** button that links to the secret administration address.

While first-run setup is pending, startup prints the full admin URL (for example `http://192.168.1.50:8080/admin/<secret>/`) together with the one-time setup code. Open that address to create the first administrator; `/admin/` and any wrong secret return a plain 404. After setup, startup logs only the player portal address; type `webui` in the server console to print the secret admin URL again. The secret is generated once per installation, stored in `data/webui.sqlite` and never written to logs or APIs. The admin panel always requires its own sign-in and separate WebUI accounts; see [Operations](docs/operations.md#secure-webui-setup) for LAN access and HTTPS proxy setup.

## Playing with others

1. Keep `server-ip: 0.0.0.0` in `config/server.yml` so the server accepts LAN connections.
2. Allow TCP `47624` (game) through the server firewall. Allow TCP `8080` only if the WebUI or News must be reachable from other computers. For internet play, forward the game port on your router.
3. Create a game account for each player with `account create <name>` in the console or through the WebUI.
4. Give players your reachable server address and the **public** key from `data/keys/public.txt`, then have them [add the server in KnightLauncherCustom](#option-a-knightlaunchercustom-recommended).
5. Restart the server after changing configuration.

The public key is safe to share with players. The matching private key stays in `data/keys/` and must never be shared.

> [!WARNING]
> The WebUI defaults to unencrypted HTTP on port `8080`. Use it only on a trusted network, or configure the [documented HTTPS reverse proxy](docs/operations.md#secure-webui-setup) before exposing administration publicly. The game port should also be exposed only when you intend to accept outside players.

## Configuration

Settings live in `config/server.yml` in a release ZIP, or `dist/config/server.yml` in a source build. Stop the server before editing; restart to apply changes.

A typical configuration:

```yaml
server-ip: 0.0.0.0
server-port: 47624
max-clients: 16

party-max-players: 4
startup-map: haven
welcome-message: Welcome to Tortodrone!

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
| `server-ip` | `0.0.0.0` | Bind address. `0.0.0.0` accepts local and LAN connections. |
| `server-port` | `47624` | Game TCP port. |
| `max-clients` | `16` | Maximum simultaneous game clients (1–1024). |
| `party-max-players` | `4` | Maximum knights in one player party (1–16). Admission policy only: the client holds no size of its own. `PartyCapacitySessionTest` puts nine knights in one party and one Training simulation and refuses the tenth, and the same run reached sixteen. The client's dungeon HUD above four is unverified. |
| `startup-map` | `haven` | Installed map folder used by the startup flow; it must be a town. |
| `welcome-message` | `Welcome to Tortodrone!` | Shown once in chat after a knight enters the world. Set `""` to disable. |
| `webui-enabled` | `true` | Enables the player portal, News and secret-path administration. |
| `webui/content_url-port` | `8080` | Shared HTTP port for the WebUI and public News. |
| `webui-public-url` | `0.0.0.0` | Automatic address selection; use a concrete address for a fixed public URL. |
| `webui-tls-mode` | `http` | Direct HTTP on a trusted network, or `reverse-proxy` for HTTPS. |
| `log-mode` | `normal` | `normal` or `debug`. Debug adds diagnostic detail. |
| `log-max-mib` | `10` | Maximum size of one rotated log file (1–1024 MiB). |
| `log-retention` | `5` | Number of rotated log files to keep (1–100). |

Useful command-line options:

| Option | Purpose |
| --- | --- |
| `--client <dir>` | Read WebUI artwork from a specific Spiral Knights installation. |
| `--skip-client-assets` | Skip artwork preparation and use fallback WebUI icons. |
| `--config <file>` | Use a different server configuration file. Runtime data stays beside the JAR. |

Unrecognized settings are refused rather than silently ignored. See [Operations](docs/operations.md) for the full reference, WebUI security, and lifecycle commands.

## Data, backups, and updates

Private runtime state lives in **`data/` beside the JAR**, regardless of the working directory:

| Path | Contents |
| --- | --- |
| `data/tortodrone.db` | Game accounts, knights, inventory, currencies, progression, and economy records. |
| `data/webui.sqlite` | WebUI identities, audit records and the secret admin path. |
| `data/keys/` | The server key pair. Preserve it across updates. |
| `data/logs/` | Rotated server logs. |
| `webui/assets/game/` | Regenerable WebUI artwork; preserved across frontend rebuilds, with no duplicate cache. |

To back up or move a deployment, stop the server and copy the **whole `data/` tree**, plus `config/` and any customized `content/`. Keep SQLite WAL/SHM files with the database.

To update:

1. Stop the server and back up `data/`, `config/`, and `content/`.
2. Replace the program files with the new release, but **keep your existing `data/`, `config/`, and customized `content/`**.
3. If the build reports customized content conflicts, prepare and validate a separate candidate; no `content-updates/` proposals are generated. Keep existing `webui/assets/game/` to avoid re-extraction.
4. Start the new version and verify login and the WebUI.

> [!CAUTION]
> Do not delete the database or regenerate keys to fix a login problem. The 0.42.0 baseline uses a fixed project marker and starts at schema 1; this build is schema 4 and applies ordered migrations after taking its own backup. A pre-0.42.0 or unknown database is refused untouched instead of migrated. Use the console `backup` command before replacing saved state.

## Run from source

Use this path to build the server yourself, modify it, or contribute.

### Build

You need **Git** and **JDK 25** on `PATH`. The included Gradle wrapper downloads build dependencies on first use; no system Gradle is required.

```sh
git clone https://github.com/N0rule/Tortodrone.git
cd Tortodrone
./gradlew build
```

On Windows, use `.\gradlew.bat build`. The first build downloads Gradle and the project dependencies. Later builds can use `--offline` once the cache is populated.

The build produces one deployment under `dist/`:

```text
dist/
  tortodrone.jar
  config/          server and combat settings
  content/         maps, items, and town definitions
  webui/           administration frontend
  plugins/         reserved; no plugin loader yet
  data/            created at runtime: accounts, databases, keys, and logs
```

Start it with:

```sh
java -jar dist/tortodrone.jar
```

Then create an account and connect the client as described in [Quick start](#quick-start). For a source build, the public key is at `dist/data/keys/public.txt`. A release ZIP uses the same layout, with these files directly beside the JAR instead of under `dist/`.

### Verify bundled opening content (optional)

The build includes Crash Site **398** and initial Rescue Camp **217** with their original layouts, collision, actors, and conversations. To check the deployment before starting:

```sh
java -cp dist/tortodrone.jar scripts/build/CheckOpeningDeployment.java dist
```

This validates the pinned scenes, entrances, and route prerequisites. It does **not** prove a full gameplay playthrough; see the [Crash Site playtest](docs/content.md#local-crash-site-playtest) for manual acceptance.

`./gradlew build` packages the server and does not run the test suite. For focused checks and contribution requirements, see [Development](docs/development.md) and [Contributing](CONTRIBUTING.md).

## Supported scope

| Area | Status |
| --- | --- |
| **Accounts and world** | Supported: knight management, native Ready Room, authoritative movement and collision, nineteen bundled maps. |
| **Opening route** | Crash Site 398 → Haven directly after the original exit/floor report. Completion, collected heat and Haven return location commit together; no skipped-mission rewards are invented. Use the [manual playtest](docs/content.md#local-crash-site-playtest) for graphical acceptance. Existing legacy Camp checkpoints are preserved; that older mission chain remains incomplete. |
| **Player systems** | Partial: persistent inventory and currencies, equipment and costumes, weapon combat, heat, and battle sprites. Individual item and action support varies. |
| **Town and social** | Partial: supported shops and crafting, auctions, Energy Exchange, chat, friends, parties, and eligible friend travel. |
| **Administration** | Supported: game account management, inventory and economy tools, News, monitoring, lifecycle controls, and read-only guild inspection through the console and WebUI. |
| **Missions** | Partial: the stock catalogue, native mission bar and gate map are served, and the Shadow Beast route runs floor-by-floor with room progress and one settlement. Every other imported route stays blocked on a missing authored lobby, an unbundled wedge scene or the pending gate-conversation semantics, and the gate map only offers a route the bundle can actually complete. |
| **Guilds** | Partial: formation, invitations, roster and ranks, the record page, the energy well, expansion purchases and theme/environment settings. Guild hall scenes, the hall editor, guild storage and the guild shop are not served, so a purchased expansion or stored theme has no visible effect yet. |
| **PvP, arcade play** | Not implemented: no arenas, teams, scoring or cabinet minigames. The bundled Arcade is an ordinary town scene. |

Imported definitions and passing serialization tests do not establish full gameplay or visual parity. See [Content](docs/content.md), the [item support inventory](docs/data/item-support.csv), and the [box support inventory](docs/data/box-support.csv) for current limits.

## Troubleshooting

### Server and setup

| Symptom | First check |
| --- | --- |
| `java` is not recognized or reports the wrong version | Install JDK 25, open a new terminal, and run `java -version`. |
| `javac` is missing | Install a full JDK 25, not a JRE, or start with `--skip-client-assets`. |
| Port already in use | Stop the other process or change the relevant port in `config/server.yml`. |
| Startup asks for a client folder | Enter the folder containing `code/projectx-pcode.jar` and `rsrc/`, or leave it blank. Use `--skip-client-assets` for unattended hosting. |
| Startup rejects settings or the database schema | Restore the previous working configuration or backup. Do not hand-edit saved state to force startup. |
| WebUI does not load | Check `webui-enabled: true`; open `http://localhost:8080/` for the player portal, and run `webui` in the server console to print the secret admin URL. |
| WebUI setup code is missing | The code is printed in the server console after startup while setup is pending. Restarting the process generates a new code. |
| Changed map content is not appearing | Validate and restart the server; resolve reported customized build conflicts in a separate candidate. See [Content](docs/content.md). |

### Client connection

| Symptom | First check |
| --- | --- |
| Client cannot connect | Confirm the server is running, the launcher points at the correct server address and port, and TCP `47624` is allowed through the firewall. |
| Secure exchange rejected | The launcher's public key must be the exact contents of `data/keys/public.txt`, including the `#` separator. |
| Private client closes immediately | Check `private-client.log` in the Spiral Knights folder; it records launcher and client startup errors. |
| Login refused | Use a Tortodrone game account created in the server console or WebUI and verify its password. Steam-installed clients work with normal username/password login, not Steam account/ticket or saved-session authentication, and are not offered Steam account conversion. Game accounts and WebUI accounts are separate. |

More diagnostic guidance is in [Operations](docs/operations.md#diagnosis). Logs are written to `data/logs/latest.log`; set `log-mode: debug` while stopped for more detail.

## Documentation

| Guide | Use it for |
| --- | --- |
| [Operations](docs/operations.md) | Hosting, WebUI security, backups, updates, and troubleshooting |
| [Commands](docs/commands.md) | Console and player/GM command syntax |
| [Content](docs/content.md) | Opening playtests, maps, items, and content editing |
| [Enemy roster](docs/enemies.md) | Stock monster families and enemy names |
| [Development](docs/development.md) | Focused tests, packaging, and client compatibility checks |
| [Tools](scripts/README.md) | Importers, exporters, and diagnostic tools |
| [Architecture](docs/architecture.md) | Identity, storage, protocol, and simulation boundaries |
| [Licensing and provenance](docs/provenance.md) | Project licensing and third-party content rights |
| [Contributing](CONTRIBUTING.md) | Contribution requirements and verification expectations |

## Project layout

```text
modules/              server implementation, six dependency-checked projects
frontend/             player portal and administration frontend, copied beside the JAR
content/              maintained server definitions and bundled maps
config/               default configuration template
scripts/              import, inspection, and compatibility tools
map-sources/          local map exports; only the guide and template are tracked
src/main/resources/   runtime seeds and redistribution notices
src/test/             standalone regression programs and fixtures
docs/                 operator guides and technical references
gradle/               pinned wrapper and dependency verification
```

## AI assistance

Tortodrone is developed with heavy AI assistance. Every code, content, and documentation change is reviewed, tested, and revised by the developer, who takes responsibility for the final result. AI accelerates research, implementation, and verification, but it does not replace human review. The project would not be possible in its current form without that assistance.

## License

Original Tortodrone code and documentation are licensed under [PolyForm Noncommercial 1.0.0](LICENSE): noncommercial use and modification are permitted under its terms, and redistributed copies must retain the [N0rule/Tortodrone attribution notice](NOTICE). This is source-available, not OSI open source.

Spiral Knights, its original content, third-party dependencies, bundled scene data, and extracted artwork retain their own rights. The project license does not grant rights to those materials. See [licensing and third-party content](docs/provenance.md), the [dependency notices](src/main/resources/THIRD-PARTY.md), and [contribution rules](CONTRIBUTING.md).
