# Changelog

Notable changes to the **Haybale** server software.

Release tags follow Paper's format: `v<mcVersion>-<build>` (for example, `v26.3-1` -> `haybale-26.3-1.jar`).

---

## [Unreleased]

### Added
- **Dynamic Activation of Brain (DAB):** Added region-thread-safe distance-based AI throttling under `performance.dab` in `config/haybale.yml` (`enabled: true`, `start-distance: 12`, `max-tick-freq: 20`, `activation-dist-mod: 8`, `blacklisted-entities: []`). Smoothly scales down distant idle mob brain and goal-selector ticks while keeping nearby mobs, combat targets, injured/riding/leashed entities, and trading/sleeping/panicking/raiding villagers at full vanilla speed.

### Changed
- **Additional SMP-Safe Performance Defaults:** Enabled `villager-acquire-poi-tasks-load-chunks: false` and dedicated-server no-op particle skips (`disable-sprint-particles`, `disable-water-splash-particles`, `disable-death-particles`) in `config/canvas-worlds.yml`, plus `environment.optimize-explosions: true` and `entities.behavior.inactive-mob-goal-selector-throttle-rate: 2` in `config/paper-world-defaults.yml` for new server installs.

---

## [26.3-11] - 2026-12-24

### Added
- **Cross-Region Entity/Player Void Setters Bridge:** Off-region calls to void `Player`/`LivingEntity` setters (`setScoreboard`, `setGameMode`, `setAllowFlight`, `setFlying`, `setHealth`, `setFoodLevel`, `setSaturation`, `setLevel`, `setExp`, `closeInventory`, `saveData`) now schedule safely onto Folia's `EntityScheduler` (`compatibility.bridges.entity-state-bridge`, default `true`, zero overhead on the owning region thread) with per-plugin `entityState` attribution.
- **Zero-Delay Folia Scheduler Compatibility:** Clamps `0L` initial delay ticks to `1L` ("next tick") in `GlobalRegionScheduler`, `RegionScheduler`, and `EntityScheduler` (`runDelayed` / `runAtFixedRate`) when compatibility is enabled, fixing plugins ported from `BukkitScheduler` (such as `InvSeePlusPlus`) while keeping negative delays strictly rejected.
- **World Metadata & Potion Mix Global-Tick Bridges:** Expanded `global-world-settings` to safely queue off-global `CraftWorld#setMetadata`, `CraftWorld#removeMetadata`, and `PaperPotionBrewer#resetPotionMixes` onto the global tick thread via `RegionizedServer#addTask`.
- **Actionable Fix Hints in `/haybale compatibility inspect <plugin>`:** Displays concise plain-English remediation hints when a plugin records runtime failures (Paper NMS errors, cross-region edits, unsupported world lifecycle/reload/tick-rate mutators, or scheduler policy rejections).

### Changed
- **Upstream Canvas Sync (`main`):** Merged `CraftCanvasMC/Canvas@46ea08cd` (fixes stale locator bar waypoints after changing worlds, Canvas `#395`).

---

## [26.3-10] - 2026-12-23

### Added
- **Entity / Player Command Dispatch Bridge:** Off-region and async `Bukkit#dispatchCommand(Entity, ...)` and `Player#performCommand(...)` calls now schedule safely onto Folia's `EntityScheduler` (`compatibility.bridges.entity-command-dispatch`, default `true`, zero overhead on the owning region thread) with per-plugin `entityCmd` attribution.
- **Read-Only `ServerTickManager` Compatibility:** Read-only `Bukkit#getServerTickManager()` getters (`getTickRate`, `isRunningNormally`, `isFrozen`, `isStepping`, `isSprinting`, `getFrozenTicksToRun`, `isFrozen(Entity)`) now return safe read-only tick state whenever compatibility is enabled, while mutators remain strictly rejected and attributed.
- **Force-Loaded Chunk Global-Tick Bridge:** Expanded `global-world-settings` to dispatch off-global `CraftWorld#setChunkForceLoaded` calls onto the global tick thread via `RegionizedServer#addTask`.

---

## [26.3-9] - 2026-12-23

### Changed
- **Safe Performance Defaults:** Enabled 7 vanilla-safe Canvas optimizations by default in new `config/canvas-server.yml` and `config/canvas-worlds.yml` files (`fluid-post-processing-algorithm: FILTERED`, `strip-lore-from-entity-items`, `alternative-player-list-tick`, `purpur-alternative-keepalive`, `enable-suffocation-optimization`, `cactus-check-survival-before-growth`, and `item-entities-wait-two-seconds-for-merge-check-always`).

---

## [26.3-8] - 2026-12-19

### Added
- **GameRule Global-Tick Bridge:** Expanded `global-world-settings` (`0010`) to dispatch off-global `CraftWorld#setGameRule` and `setGameRuleValue` calls onto the global tick thread after eager validation.
- **Per-Plugin Bridge Tracking:** Attributed hits across all bridges (`teleportAsync`, `worldTimeWeather`, `worldSettings`, `consoleCmd`, `tps`, plus legacy scheduler) to calling plugins in `/haybale compatibility inspect <plugin>`, `/haybale diagnostics`, and exported reports.
- **Per-Plugin Bridge Overrides:** Added `compatibility.bridges.plugin-overrides` in `config/haybale.yml` (hot-reloadable, zero overhead when empty) to toggle individual bridges per plugin.
- **JSON Diagnostics Export:** Added `/haybale diagnostics report json` to export structured reports to `logs/haybale-diagnostics-<timestamp>.json` off-thread.

---

## [26.3-7] - 2026-12-17

### Changed
- **Upstream Attribution in `/ver`:** Simplified foundation label to `Canvas (GPL-3.0)`.
- **Clean Branch & Tag Labels in `/ver`:** Tagged release builds now report their actual branch/tag (e.g. `main#7`) instead of detached `HEAD#7`.
- **Linux `/proc/cpuinfo` Fallback:** Added a startup fallback for host CPU model detection inside minimal Linux/Docker containers when OSHI returns empty.

---

## [26.3-6] - 2026-12-14

### Added
- **Console Command Dispatch Bridge:** Off-global `Bukkit#dispatchCommand(ConsoleCommandSender, ...)` calls now queue safely onto the global tick thread via `RegionizedServer#addTask` (`compatibility.bridges.global-console-command-dispatch`, default `true`, hot-reloadable) with a `GLOBAL_CONSOLE_COMMAND` bridge counter.
- **Per-Plugin Legacy Scheduler Hits:** `/haybale compatibility inspect <plugin>` and `/haybale diagnostics report` now show per-plugin bridged legacy task counts (`async`, `sync`).
- **Async Startup Update Notice:** Optional off-thread GitHub Releases check after startup (`compatibility.check-for-updates`, default `true`) that logs one notice if a newer build is out and pre-warms `/haybale version`.
- **bStats Compatibility Mode Chart:** Added a `compatibility_mode` SimplePie chart (`ALLOW_UNMARKED`, `EXPERIMENTAL`, `STRICT`, `DISABLED`) in `Metrics.java`.
- **Failing Plugins Filter:** Added `/haybale compatibility failures` (`haybale.command.compatibility.failures`) to list only failing plugins sorted by failure count plus recent error summary.
- **Server Load Context in Diagnostics:** `/haybale diagnostics` and `/haybale diagnostics report` now include loaded worlds, active regions, online players, and top legacy scheduler users.
- **Remaining `UNSUPPORTED_API` Hooks & Startup Advisories:** Added `UNSUPPORTED_API` attribution on `MCUtil#ensureMain` and `SparksFly#executeMainThreadTasks` (`0013-HB-06-Remaining-Unsupported-API-Attribution.patch`), plus log-only startup advisories for unmarked known-incompatible plugins (`Multiverse-Core`, Paper `FastAsyncWorldEdit`).

---

## [26.3-5] - 2026-12-14

### Added
- **Processor Model & Update Check in `/ver`:** `/ver`, `/version`, and `/haybale version` now show the cached host CPU model (`CPU <model> (<count>)`) and check `HaybaleMC/Haybale` GitHub Releases (cached 12 minutes, silent offline fallback, never blocks tick threads).
- **Bridge Usage Counters:** Added per-bridge hit counters (`LEGACY_ASYNC_SCHEDULER`, `LEGACY_SYNC_SCHEDULER`, `LEGACY_TELEPORT_ASYNC`, `GLOBAL_WORLD_TIME_WEATHER`, `GLOBAL_WORLD_SETTINGS`, `OFF_REGION_TPS_FALLBACK`) shown in `/haybale diagnostics` and `/haybale diagnostics report`.
- **Global-Tick World Settings Bridge:** Added `0010-HB-05-Global-Tick-World-Settings-Bridge.patch` and `compatibility.bridges.global-world-settings` (default `true`, hot-reloadable) to run off-global `setPVP`, `setHardcore`, `setTicksPerSpawns`, and `setSpawnLimit` calls on the global tick thread via `RegionizedServer#addTask` after validating arguments.

### Changed
- **Upstream Canvas Sync:** Merged upstream `CraftCanvasMC/Canvas` (`0cb80d2c`, Paper `1f0289c0`).

---

## [26.3-4] - 2026-12-13

### Added
- **Per-Bridge Config Toggles:** Added `compatibility.bridges` booleans (`legacy-teleport-async`, `global-world-time-weather`, `off-region-tps-fallback`, default `true`, hot-reloadable), `0009-HB-05-Configurable-Off-Region-TPS-Fallback.patch`, and bridge status lines in `/haybale compatibility`.
- **Diagnostics Report Export:** Added `/haybale diagnostics report` (`haybale.command.diagnostics.report`) to save a plain-text report to `logs/haybale-diagnostics-<timestamp>.txt` off-thread.

### Changed
- **Build Metadata & Startup Cleanups:** `Build-Time` now uses `BUILD_STARTED_AT` or the Git commit timestamp instead of `1970-01-01T00:00:00Z`; updated `Brand-Website` and fallback URL to `https://github.com/HaybaleMC/Haybale`; skipped CanvasMC's build-channel HTTP check when running Haybale.

---

## [26.3-3] - 2026-12-13

### Added
- **Global-Tick World Time & Weather Bridge:** Added `0007-HB-05-Global-Tick-World-Time-and-Weather-Bridge.patch` so off-global `setTime`, `setFullTime`, `setStorm`, `setThundering`, `setWeatherDuration`, `setThunderDuration`, and `setClearWeatherDuration` calls validate arguments first and run on the global tick thread via `RegionizedServer#addTask`.
- **Legacy Teleport Async Bridge:** Added `0008-HB-05-Legacy-Entity-Teleport-Async-Bridge.patch` so legacy `Entity#teleport` and `Player#teleport` calls forward to `teleportAsync(...)` without blocking tick threads.

---

## [26.3-2] - 2026-12-12

### Added
- **Unsupported API Tracking:** Added error-path tracking (`UNSUPPORTED_API`) on Folia/Canvas `UnsupportedOperationException` stubs (`CraftEntity#teleport0`, `CraftPlayer#teleport0`, `CraftServer#unloadWorld/reload/reloadData/restart/dispatchCommand/getTPS/getAverageTickTime`, all `CraftServerTickManager` methods, `CraftWorld#getTickableTileEntityCount`, and `PaperDatapack#setEnabled`).
- **Startup Summary & Counter Reset:** Added a post-enable startup compatibility summary log line and `/haybale compatibility clear` (`haybale.command.compatibility.clear`) to reset failure counts without restarting.

---

## [26.3-1] - 2026-12-12

### Added
- **Haybale Branding & Version Info:** Added `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) while keeping Paper/Folia/Canvas brand checks working, Paper-style JAR output (`haybale-26.3-<build|dev>.jar`), `HaybaleVersionFetcher`, separate bStats reporting, and `/haybale version`.
- **Compatibility Config:** Added `config/haybale.yml` loaded before plugin discovery (`ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL` defaults, `blocked-plugins`, and `strictFallback()` on invalid YAML).
- **Honest Plugin Loading:** Wired `HaybalePluginLoadGate` into Paper/Spigot loaders and `CraftMagicNumbers#checkSupported` without faking `PluginMeta#isFoliaSupported()`.
- **Legacy Scheduler Bridge:** Added `HaybaleLegacySchedulerBridge` in `CraftScheduler` and `PaperPluginInstanceManager#disablePlugin` (async tasks to `FoliaAsyncScheduler`, 5 sync modes, clean cancel and disable handling).
- **Paper / Bukkit Multi-Region Fixes:** Synchronized `MetadataStoreBase`, thread-safe `PermissibleBase` snapshots + Folia timed attachments, strict `dispatchCommand` ownership checks, real `getTickTimes()` samples, and off-region `getTPS()` / `getAverageTickTime()` fallback.
- **Error Tracking & Operator Commands:** Added per-plugin failure tracking on `TickThread`, `RegionizedServer#ensureGlobalTickThread`, and `PaperEventManager`, plus `/haybale compatibility` (`plugins`, `inspect`, `reload`) and `/haybale diagnostics`.
