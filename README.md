<div align="center">
  <img src="./assets/Haybale.svg" alt="Haybale" width="210" />
  <h1>Haybale</h1>
  <p>A region-threaded Minecraft server fork of <a href="https://github.com/CraftCanvasMC/Canvas">Canvas</a> (Folia / Paper) focused on practical plugin compatibility and diagnostics without weakening region-threading safety.</p>
  <p>
    <a href="https://github.com/HaybaleMC/Haybale/releases"><img src="https://img.shields.io/github/v/release/HaybaleMC/Haybale?include_prereleases&label=release&color=ca8a04" alt="Release" /></a>
    <a href="https://github.com/HaybaleMC/Haybale/actions"><img src="https://img.shields.io/github/actions/workflow/status/HaybaleMC/Haybale/haybale-ci-release.yml?branch=main&label=CI" alt="CI Status" /></a>
    <a href="https://discord.gg/hZAaKgrHAW"><img src="https://img.shields.io/badge/Discord-Join-5865F2?logo=discord&logoColor=white" alt="Discord" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL-3.0" /></a>
  </p>
</div>

---

## Why Haybale?

Folia and Canvas split the world into independent regions that tick in parallel on dedicated thread pools — unlocking high-player-count scaling, but breaking many traditional Paper/Bukkit plugins that still assume a single main thread.

**Haybale** bridges that gap carefully:
- **Safe bridges where region threading allows it:** Legacy async/sync scheduling, non-blocking `Entity#teleport` -> `teleportAsync` redirection, global-tick world time/weather setters, and thread-safe metadata/permission/TPS APIs.
- **Zero safety compromises:** `TickThread` and `RegionizedServer` ownership guards are never disabled or weakened. Unsafe cross-region block, chunk, or entity access still fails hard and gets attributed directly to the calling plugin.
- **Clean upstream separation:** All Haybale code lives in `io.haybale.haybale.*` and isolated Weaver `features/` patches on top of untouched Canvas base, file, and source patches.

> **Experimental:** Haybale is not a single-threaded Paper drop-in replacement. Correctness and world integrity always win over compatibility.

---

## How It Works

### 1. Honest Plugin Loading
- Controls unmarked plugins via `STRICT`, `EXPERIMENTAL`, or `ALLOW_UNMARKED` (default) in `config/haybale.yml`, loaded early before plugin discovery.
- `PluginMeta#isFoliaSupported()` is never spoofed — unmarked plugins always report `false`.
- `blocked-plugins` (including `provides` aliases) hard-blocks known-incompatible plugins even under `ALLOW_UNMARKED`.
- Malformed YAML automatically locks down to `strictFallback()`.

### 2. Safe Compatibility Bridges (`compatibility.enabled: true`)
| Area | Haybale Behavior | When `enabled: false` |
| :--- | :--- | :--- |
| **Legacy Async Scheduler** | Routes `BukkitScheduler` async tasks safely to `FoliaAsyncScheduler` with cancellation & plugin-disable cleanup. | Strict Folia rejection |
| **Legacy Sync Scheduler** | Runs on the caller's concrete owning region when on a region thread; off-region follows `legacy-sync-mode` (`CALLER_REGION_OR_GLOBAL` by default). | Strict Folia rejection |
| **Entity / Player Teleport** | Non-blockingly delegates `Entity#teleport` / `Player#teleport` to Folia `teleportAsync(...)` (preserving alive/valid/connection/vehicle checks). | Throws `UnsupportedOperationException` + records `UNSUPPORTED_API` |
| **World Time, Weather & Settings** | Eagerly validates arguments and dispatches off-global void setters (`setTime`, `setFullTime`, `setStorm`, `setThundering`, weather durations, `setPVP`, `setHardcore`, `setSpawnLimit`, `setTicksPerSpawns`) onto the global tick thread via `RegionizedServer#addTask` (zero overhead on global tick). | Strict `ensureGlobalTickThread` throw |
| **Paper / Bukkit APIs** | Multi-region synchronized `MetadataStoreBase`, atomic `PermissibleBase` snapshots + Folia timed attachments, strict `dispatchCommand` ownership checks, real `getTickTimes()` samples, and safe off-region `getTPS()` / `getAverageTickTime()` fallback. | Strict Folia/Canvas behavior |

### 3. Runtime Failure Attribution
Zero-happy-path-overhead error hooks capture and attribute `THREAD_VIOLATION`, `SCHEDULER_UNSUPPORTED`, `UNSUPPORTED_API`, and `EVENT_FAILURE` per plugin, emit a post-enable startup compatibility summary, and expose live inspection and counter reset via `/haybale`.

---

## Known Boundaries

Haybale intentionally **does not** work around APIs that cannot be made safe under region threading:
- Synchronous world unloading (`Server#unloadWorld` — use Canvas's `Server#unloadWorldAsync`)
- Server reload/restart stubs (`Server#reload`, `Server#reloadData`, `Server#restart`, `PaperDatapack#setEnabled`) and `ServerTickManager`
- Paper-only NMS adapters accessing removed single-threaded internals (e.g., Paper FAWE reading `MinecraftServer.currentTick`)
- Cross-region or cross-world synchronous block/chunk/entity access (e.g., Multiverse-Core `BlockSafety`)

For real-world tested plugin results on Minecraft `26.3`, see [docs/COMPATIBILITY_MATRIX.md](docs/COMPATIBILITY_MATRIX.md).

---

## Configuration (`config/haybale.yml`)

Out of the box, Haybale runs with zero-config defaults (`ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL`) while keeping `TickThread` guards and `blocked-plugins` active:

```yaml
compatibility:
  enabled: true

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
    off-region-tps-fallback: true

  diagnostics:
    record-runtime-failures: true
    max-failure-samples-per-plugin: 25
```

---

## Commands

All operator commands live under `/haybale` (permission `haybale.command.<subcommand>`, defaulting to admin/op). Upstream `/canvas` commands are untouched.

| Command | Description |
| :--- | :--- |
| `/haybale version` | Build metadata, Minecraft version, upstream Canvas/Folia foundation, and JVM/system info. |
| `/haybale compatibility` | Active compatibility policy, plugin status counts, and runtime failure totals. |
| `/haybale compatibility plugins` | All evaluated plugins with status (`DECLARED_FOLIA_SUPPORTED`, `EXPERIMENTAL_APPROVED`, `VERIFIED_COMPATIBLE`, `KNOWN_INCOMPATIBLE`, `REJECTED_UNMARKED`) and failure count. |
| `/haybale compatibility inspect <plugin>` | Detailed policy reason, categorized failure counts (`thread`, `scheduler`, `api`, `events`), and recent bounded samples. |
| `/haybale compatibility reload` | Reloads `config/haybale.yml` at runtime (invalid YAML preserves the active policy). |
| `/haybale compatibility clear` | Resets recorded failure counters and samples without restarting, keeping plugin evaluations (`haybale.command.compatibility.clear`). |
| `/haybale diagnostics` | Active region scheduler backend, heap/CPU stats, per-bridge usage counters, categorized failures, and top failing plugins. |
| `/haybale diagnostics report` | Exports a paste-ready plain-text diagnostics snapshot to `logs/haybale-diagnostics-<timestamp>.txt` (`haybale.command.diagnostics.report`). |

---

## Building & Testing

**Requirements:** Java **25** (JDK 25+) and Git (`user.name` / `user.email` set; on Windows, run `git config --global core.longpaths true`).

```bash
# Apply upstream Paper, Canvas, and Haybale Weaver patches
./gradlew applyAllPatches

# Build Paperclip server JAR (canvas-server/build/libs/haybale-<mcVersion>-<build|dev>.jar)
./gradlew createPaperclipJar

# Run API tests and Haybale unit test suite
./gradlew :canvas-api:test
./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"

# Rebuild Haybale Weaver feature patches (use --max-workers=1 on Windows)
./gradlew :canvas-server:rebuildAllServerFeaturePatches --max-workers=1
```

Live multi-region integration tests & benchmarks:

```bash
# Linux / macOS (also executed automatically in GitHub Actions CI)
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

## Documentation

- [Pterodactyl Egg (`egg-haybale.json`)](docs/pterodactyl/egg-haybale.json)
- [Development, Patch & Release Guidelines](docs/DEVELOPMENT_GUIDELINES.md)
- [Changelog](CHANGELOG.md)
- [Compatibility & Integration Testing Matrix](docs/COMPATIBILITY_MATRIX.md)
- [Performance Benchmark Report](docs/BENCHMARKS.md)
- [Experimental Release Notes](docs/RELEASE_NOTES_EXPERIMENTAL.md)

## License

Haybale is licensed under the **[GNU General Public License v3.0](LICENSE)** and preserves all upstream copyright and licensing notices from **CanvasMC**, **Folia**, **Paper**, **Luminol**, **Leaf**, **Lithium**, **Purpur**, and **C2ME** (`canvas-server/src/main/resources/META-INF/licenses/`).
