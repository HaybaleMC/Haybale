<div align="center">
  <img src="./assets/Haybale.svg" alt="Haybale" width="210" />
  <h1>Haybale</h1>
  <p>A region-threaded Minecraft server fork of <a href="https://github.com/CraftCanvasMC/Canvas">Canvas</a> (Folia / Paper) that helps regular Paper/Bukkit plugins work safely without disabling thread checks.</p>
  <p>
    <a href="https://github.com/HaybaleMC/Haybale/releases"><img src="https://img.shields.io/github/v/release/HaybaleMC/Haybale?include_prereleases&label=release&color=ca8a04" alt="Release" /></a>
    <a href="https://github.com/HaybaleMC/Haybale/actions"><img src="https://img.shields.io/github/actions/workflow/status/HaybaleMC/Haybale/haybale-ci-release.yml?branch=main&label=CI" alt="CI Status" /></a>
    <a href="https://discord.gg/hZAaKgrHAW"><img src="https://img.shields.io/badge/Discord-Join-5865F2?logo=discord&logoColor=white" alt="Discord" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL-3.0" /></a>
  </p>
</div>

---

## Why Haybale?

Folia and Canvas split worlds into separate regions that tick in parallel. That scales well for big servers, but it breaks a lot of Paper/Bukkit plugins written for a single main thread.

Haybale helps bridge that gap without breaking Folia's rules:
- **Safe bridges:** Translates legacy async/sync schedulers, `Entity#teleport`, world time/weather/settings setters, metadata, permissions, and TPS queries onto Folia's real thread-safe APIs.
- **No disabled thread checks:** `TickThread` and `RegionizedServer` guards stay on. If a plugin reads or writes blocks, chunks, or entities across regions, it still throws and gets logged under that plugin.
- **Clean fork layout:** Haybale code stays in `io.haybale.haybale.*` and `features/` patches. Upstream Canvas base, file, and source patches are never modified.

> **Experimental:** Haybale is not a drop-in Paper replacement. World safety always comes before plugin compatibility.

---

## What It Changes

### 1. Plugin Loading
- Controls unmarked plugins via `STRICT`, `EXPERIMENTAL`, or `ALLOW_UNMARKED` (default) in `config/haybale.yml`.
- `PluginMeta#isFoliaSupported()` is never faked. Unmarked plugins still return `false`.
- `blocked-plugins` blocks known-broken plugins (including `provides` aliases), even in `ALLOW_UNMARKED` mode.
- Broken YAML falls back to `STRICT` mode automatically.

### 2. Compatibility Bridges (`compatibility.enabled: true`)
| Feature | Enabled | Disabled |
| :--- | :--- | :--- |
| **Async Scheduler** | Routes `BukkitScheduler` async tasks to `FoliaAsyncScheduler` with cancel and disable cleanup. | Throws (default Folia behavior) |
| **Sync Scheduler** | Runs on the caller's region when called from a region thread; off-region follows `legacy-sync-mode` (`CALLER_REGION_OR_GLOBAL` by default). | Throws (default Folia behavior) |
| **Entity / Player Teleport** | Forwards `Entity#teleport` and `Player#teleport` to `teleportAsync(...)` without blocking tick threads. | Throws `UnsupportedOperationException` |
| **World Time, Weather & Settings** | Checks arguments first, then queues off-global `setTime`, `setFullTime`, weather, `setPVP`, `setHardcore`, `setSpawnLimit`, and `setTicksPerSpawns` calls onto the global tick thread. | Throws `ensureGlobalTickThread` |
| **Console Commands** | Queues off-global `Bukkit#dispatchCommand(ConsoleCommandSender, ...)` calls onto the global tick thread. | Throws `ensureGlobalTickThread` |
| **Paper / Bukkit APIs** | Thread-safe `MetadataStoreBase` and `PermissibleBase` (with Folia timed attachments), real `getTickTimes()`, and safe off-region `getTPS()` / `getAverageTickTime()` fallback. | Default Folia/Canvas behavior |

### 3. Error Tracking
When a plugin hits a thread violation, scheduler error, unsupported API, or event crash, Haybale records it under that plugin, prints a startup summary after plugins enable, and lets you inspect or clear counts with `/haybale`.

---

## What Haybale Does Not Bypass

Some APIs cannot be made safe under region threading, so Haybale leaves them blocked:
- Sync world unloading (`Server#unloadWorld`, use `Server#unloadWorldAsync` instead)
- Reload/restart stubs (`Server#reload`, `Server#reloadData`, `Server#restart`, `PaperDatapack#setEnabled`) and `ServerTickManager`
- Paper-only NMS code reading removed single-threaded fields (like Paper FAWE reading `MinecraftServer.currentTick`)
- Sync block, chunk, or entity access across regions or worlds (like Multiverse-Core `BlockSafety`)

See [docs/COMPATIBILITY_MATRIX.md](docs/COMPATIBILITY_MATRIX.md) for tested Minecraft `26.3` plugin results.

---

## Config (`config/haybale.yml`)

Haybale works out of the box with `ALLOW_UNMARKED` and `CALLER_REGION_OR_GLOBAL` while keeping all thread checks active:

```yaml
compatibility:
  enabled: true
  check-for-updates: true

  plugin-loading:
    mode: ALLOW_UNMARKED # STRICT | EXPERIMENTAL | ALLOW_UNMARKED
    approved-unmarked-plugins: []
    blocked-plugins: []
    warn-on-experimental-load: true

  scheduler:
    legacy-async-bridge: true
    legacy-sync-mode: CALLER_REGION_OR_GLOBAL # REJECT | CALLER_REGION_OR_REJECT | CALLER_REGION_OR_EXPLICIT_GLOBAL | CALLER_REGION_OR_GLOBAL | EXPLICIT_GLOBAL_ONLY
    global-sync-approved-plugins: []

  bridges:
    legacy-teleport-async: true
    global-world-time-weather: true
    global-world-settings: true
    global-console-command-dispatch: true
    off-region-tps-fallback: true

  diagnostics:
    record-runtime-failures: true
    max-failure-samples-per-plugin: 25
```

---

## Commands

All Haybale commands live under `/haybale` (permission `haybale.command.<subcommand>`, op by default). `/canvas` commands stay untouched.

| Command | What it does |
| :--- | :--- |
| `/haybale version` | Shows build info, Minecraft version, Java/OS/CPU info, and cached release status. |
| `/haybale compatibility` | Shows active config, bridge toggles, plugin status counts, and failure totals. |
| `/haybale compatibility plugins` | Lists all evaluated plugins with their status and failure count. |
| `/haybale compatibility failures` | Lists only plugins with recorded failures, sorted highest-first (`haybale.command.compatibility.failures`). |
| `/haybale compatibility inspect <plugin>` | Shows why a plugin was loaded/blocked, bridged legacy task counts, error counts, and recent errors. |
| `/haybale compatibility reload` | Reloads `config/haybale.yml` (invalid YAML keeps the current config). |
| `/haybale compatibility clear` | Resets error counts without restarting (`haybale.command.compatibility.clear`). |
| `/haybale diagnostics` | Shows active region scheduler, worlds/regions/players, memory/CPU, bridge hit counts, top legacy scheduler users, and top failing plugins. |
| `/haybale diagnostics report` | Saves a plain-text diagnostics report to `logs/haybale-diagnostics-<timestamp>.txt` (`haybale.command.diagnostics.report`). |

---

## Building & Testing

**Requirements:** Java **25** and Git (`user.name` / `user.email` set; on Windows run `git config --global core.longpaths true`).

```bash
# Apply Paper, Canvas, and Haybale patches
./gradlew applyAllPatches

# Build the server JAR (canvas-server/build/libs/haybale-<mcVersion>-<build|dev>.jar)
./gradlew createPaperclipJar

# Run unit tests
./gradlew :canvas-api:test
./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"

# Rebuild Haybale patches (use --max-workers=1 on Windows)
./gradlew :canvas-server:rebuildAllServerFeaturePatches --max-workers=1
```

Run live integration tests or benchmarks:

```bash
# Linux / macOS
./gradlew createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
./scripts/run-integration-tests.sh
```

```powershell
# Windows PowerShell
.\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1

.\gradlew.bat createPaperclipJar :haybale-benchmark-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-disabled"
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-enabled" -EnableCompat
```

---

## bStats

[![bStats](https://bstats.org/signatures/server-implementation/Haybale.svg)](https://bstats.org/plugin/server-implementation/Haybale/36031)

---

## Docs

- [Website](https://haybalemc.github.io/) (`HaybaleMC.github.io`)
- [Documentation Site](https://haybalemc.github.io/docs/) (`HaybaleMC/docs`)
- [Pterodactyl Egg (`egg-haybale.json`)](docs/pterodactyl/egg-haybale.json)
- [Development & Release Guide](docs/DEVELOPMENT_GUIDELINES.md)
- [Changelog](CHANGELOG.md)
- [Plugin Compatibility List](docs/COMPATIBILITY_MATRIX.md)
- [Benchmarks](docs/BENCHMARKS.md)
- [Patch & Architecture Overview](docs/RELEASE_NOTES_EXPERIMENTAL.md)

## License

Haybale is licensed under **[GPL-3.0](LICENSE)** and keeps all upstream notices from **CanvasMC**, **Folia**, **Paper**, **Luminol**, **Leaf**, **Lithium**, **Purpur**, and **C2ME** (`canvas-server/src/main/resources/META-INF/licenses/`).
