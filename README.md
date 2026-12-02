# 1uze

English · [简体中文](README_zh-CN.md) · [繁體中文](README_zh-TW.md)

A private server for Genshin Impact **7.2.0**, built on Grasscutter, with a web panel for player accounts, quick commands and a command builder.

> This is a research and preservation project. It is not affiliated with, endorsed by, or connected to HoYoverse / miHoYo in any way, and it is not for commercial use.

> [!WARNING]
> 7.2 support is still in progress and there are many bugs. Some features that worked on 7.1 do not work yet; see [docs/protocol-7.2-gaps.md](docs/protocol-7.2-gaps.md) for the protocol messages and fields that are still missing.

If you can fix a bug, please help me.

## What this fork adds

| | |
| --- | --- |
| **Web panel** | A player-facing management page on its own port: register with a game UID, run quick commands, send mail, build commands. See [Web panel](#web-panel). |
| **Themed landing page** | The dispatch root `/` serves a landing page with the version, build and live player count instead of a one-line fallback. |
| **Login crash fix** | `CityInfoData` gained the no-arg constructor Morphia needs, so players with saved statue/city progress can log in again. |

## Requirements

|             |                                                                                                                                                                                                                                   |
| ----------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Java        | **JDK 21** to build and **Java 21** to run. 1uze uses Java 21 APIs such as virtual threads.                                                                                                                                     |
| MongoDB     | Community Server. Must be running before the server starts.                                                                                                                                                                       |
| Game client | Genshin Impact 7.2.0. The official client checks the region's signature, so it needs a client patch to connect to a private server, such as [hk4e-patch-universal](https://github.com/KitsukiDev/hk4e-patch-universal). 1uze does not ship one. |
| Resources   | A 7.2.0 resource pack, extracted to `resources/` in the server directory. If you don't have Resources, you can download it [here](https://github.com/MeChen618/AstaPS-Resource).                                                  |

## Docker

To use a local development environment instead, see [Building](#building) and [Running](#running).

Docker Compose provides the build tools, Java runtime, and MongoDB; Java, MongoDB, and Node.js do not need to be installed on the host. These steps use Docker Compose v2 and work on Windows, macOS, and Linux. Refer to the [Docker documentation](https://docs.docker.com/get-started/) for installation instructions.

> [!NOTE]
> Node.js is only needed to build the in-game handbook. The handbook is not required to run the server. The handbook build process is also currently broken.

Create the Compose environment file:

```sh
cp .env.example .env
```

Edit `.env` to choose the Gradle/JDK, Node.js, Java runtime, and MongoDB image tags, or to change published ports. Compose reads `.env` automatically.

On Linux, the containers run as `ASTAPS_UID`:`ASTAPS_GID` (default `1000:1000`) and write to bind-mounted host directories. Set both to your own IDs (`id -u` and `id -g`) and create the directories before the first start, otherwise Docker creates them as root and the server cannot write its config or logs:

```sh
mkdir -p docker_volumes/astaps-run docker_volumes/astaps-dev/gradle-cache docker_volumes/astaps-dev/handbook-node-modules
```

Docker Desktop on Windows and macOS works with the defaults.

MongoDB is published on `127.0.0.1` only: port `27017` for the run deployment and `27018` for the dev one (`MONGO_RUN_PORT`, `MONGO_DEV_PORT`). Containers reach it by service name, so these ports are only for database tools on the host.

### Development

Open a development shell with the checkout bind-mounted. The dev profile starts a separate MongoDB service and keeps its database storage separate from the run deployment. MongoDB files, Gradle's user-home cache, and generated handbook dependencies live under `docker_volumes/astaps-dev/`.

```sh
docker compose --profile dev run --service-ports --rm astaps-dev
```

Inside the container, run Gradle as mentioned in [Building](#building). The checkout is mounted at `/workspace`, and the working directory is set there.

Gradle's user-home cache persists under `docker_volumes/astaps-dev/gradle-cache`, while project outputs remain in the bind-mounted checkout. The “incompatible/stopped Daemons could not be reused” warning is harmless if Gradle recovers. Keep `config.json` under the checkout root, not in the container filesystem, when specifying local development paths.

### Compile and run

The `astaps-run` service builds the jar and starts the server with a named MongoDB:

```sh
docker compose --profile run up --build astaps-run
```

On first start it writes `docker_volumes/astaps-run/config.json`. Edit that file, then restart the service. The dispatch server, game server and web panel ports follow whatever the Compose file publishes.

## Building

Check that both Java commands resolve to version 21 before building:

```
java -version
javac -version
```

Then build with:

```
./gradlew jar -PskipHandbook=1
```

`grasscutter-7.2.0.jar` lands in the project root. Drop `-PskipHandbook=1` to build the in-game handbook as well; that step needs NodeJS and fails without it.

On Windows use `./gradlew.bat`.

For a failed build, keep the console output starting at `FAILURE: Build failed with an exception`
and the first `error:` / `Caused by:` line. `build/reports/problems/problems-report.html` can
contain only deprecation warnings; that report alone does not identify a build failure.
Use `./gradlew.bat jar -PskipHandbook=1 --stacktrace` to capture the actual error.
On Windows 10, use Windows Terminal with a font containing Chinese glyphs; in a legacy
Command Prompt run `chcp 65001` before launching Java. Log files are written as UTF-8.

## Running

1. Start MongoDB.
2. Put a 7.2.0 resource pack in `resources/`.
3. Run the jar once. It writes a `config.json` and stops if anything essential is missing.
4. Start it again. The dispatch server listens on `8088` and the game server on `22101` by default.
5. Point the client at the dispatch server: [GrasscutterTools](https://github.com/jie65535/GrasscutterCommandGenerator) has a built-in proxy, or use Fiddler, mitmproxy or a client patch.

New configurations enable quests by default. For an existing installation with an empty quest log,
check `server.game.gameOptions.questing.enabled` and `server.game.enableScriptInBigWorld` in
`config.json`; both must be `true`. Docker uses `docker_volumes/astaps-run/config.json`.
Explicitly disabled settings are preserved on upgrade. Keep `questing.triggerAllOnLogin` at
`false` unless you want the bulk quest-acceptance sweep when logging in. Restart after editing.

## Web panel

The panel is a separate HTTP listener so it can be firewalled independently of the port the game
client talks to. It is off by default.

```json
"gm": {
  "enabled": true,
  "bindAddress": "0.0.0.0",
  "bindPort": 8090,
  "sessionHours": 12,
  "ownerUid": 0,
  "ownerUsername": "1uze",
  "ownerPassword": "change-me-to-a-long-password"
}
```

Add that block to `server.http` and restart. Open `http://<address>:8090/gm`.

### Accounts

- **Registration is self-service and always lands on player permissions.** A player enters a
  username, a password and their in-game UID; the panel mails a six-digit code to that UID's
  in-game inbox (10 minutes, 5 attempts, 3 requests per address per hour). Confirming the code
  binds the account to that UID permanently.
- **One built-in account holds every permission.** Set `ownerUsername` and `ownerPassword` to
  enable it. It has no database row and is never printed to the console, so a leaked config is the
  only way to learn it — protect the file.
- **`ownerUid`** optionally promotes the account that registers with that game UID, which avoids
  putting a password in the config at all. `0` disables it.
- Passwords are stored as PBKDF2-HMAC-SHA256, 150,000 rounds with a random salt. Sessions are
  in-memory tokens and die with the process.

### Permissions

| Role | Default access |
| --- | --- |
| 服主 (`OWNER`) | Everything |
| 运营 (`ADMIN`) | Everything except user management |
| 玩家 (`PLAYER`) | Quick commands only |

The owner can also grant individual permissions on top of a role: `quick`, `players`, `mail`,
`command`, `quick.manage`, `users`.

Players are always forced to their own bound UID: a quick command runs against the caller's UID,
and a stored command containing a target selector (`@`) is rejected.

### Pages

Overview · Quick commands · Players · Mail · Command console · Command builder · Quick command
management · User management.

The builder ships 16 templates in four groups (items, characters, world, administration) and
searches item / avatar / monster names against the server's own game data. Commands are composed
server-side, so the browser never sends a raw command string for a template.

### Screenshots

| Login / register | Overview |
| --- | --- |
| ![Login](docs/images/gm-login.png) | ![Overview](docs/images/gm-overview.png) |

| Command builder | User management |
| --- | --- |
| ![Command builder](docs/images/gm-builder.png) | ![User management](docs/images/gm-users.png) |

## Commands

In-game commands use `/`; the server console omits it. Use `help` to list commands, or `help <command> [subcommand...]` for syntax and aliases. The console supports Tab completion; invalid arguments show the matching syntax.

Player selectors: `@UID`, `username@`, or `username@UID`. Account management is console-only.

```text
help teleport pos
give 202 --amount 3 @10001
```

See the [CLI migration guide](docs/cli-picocli-migration.md) for details and the [command API v5 guide](docs/plugin-command-api-v5.md) for plugins.

## Licence

Released under the **GNU General Public License v3.0**. See [`LICENSE`](LICENSE).

`LICENSE-ClassGraph.txt` is not this project's licence. ClassGraph is an MIT-licensed dependency whose compiled classes ship inside `grasscutter-7.2.0.jar`, and MIT asks only that its notice remain with the distribution.

## Credits

This server is based on **Grasscutter**, and this fork continues **AstaPS** by **MeChen618**.
Reference projects: **LunaGC**, **HunkyMeow**.

The client patch linked under Requirements, [hk4e-patch-universal](https://github.com/KitsukiDev/hk4e-patch-universal), is a copy of [capyb2222/animegamepatch](https://github.com/capyb2222/animegamepatch), maintained by **capyb2222** and based on the original hk4e-patch by [xeondev](https://git.xeondev.com/reversedrooms/hk4e-patch) and the original hk4e-patch-universal by [oureveryday](https://github.com/oureveryday/).

The import commit at the root of this repository credits by name the authors whose work it carries.

## Proto Sources

Protocol definitions sourced from **Shizuki♡**. NT is from **Shizuki♡**.
