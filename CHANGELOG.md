# Changelog

All notable changes to the **Haybale** server software are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and release tags follow Paper style `v<mcVersion>-<build>` (for example, `v26.3-1` → `haybale-26.3-1.jar`).

---

## [Unreleased]

---

## [26.3-4] - 2026-12-13

### Added
- **Per-Bridge Config Toggles (`HB-02` / `HB-05`):** Added optional, backward-compatible `compatibility.bridges` booleans (`legacy-teleport-async`, `global-world-time-weather`, `off-region-tps-fallback`, defaulting to `true` and hot-reloadable via `/haybale compatibility reload`), isolated patch `0009-HB-05-Configurable-Off-Region-TPS-Fallback.patch`, and bridge status display in `/haybale compatibility`.
- **Diagnostics Report Export (`HB-06`):** Added `/haybale diagnostics report` (permission `haybale.command.diagnostics.report`) to export a plain-text diagnostics snapshot asynchronously to `logs/haybale-diagnostics-<timestamp>.txt`.

### Changed
- **Boot Metadata & Build Timestamp (`HB-01`):** `Build-Time` now uses `BUILD_STARTED_AT` or falls back to the Git commit ISO-8601 timestamp instead of `1970-01-01T00:00:00Z`; updated manifest `Brand-Website` and `HaybaleVersionFetcher` fallback URL to `https://github.com/HaybaleMC/Haybale`; skipped CanvasMC's startup build-channel HTTP check when running Haybale to remove the `[CanvasMC] Running unknown build channel` warning.

---

## [26.3-3] - 2026-12-13

### Added
- **Global-Tick World Time & Weather Bridge (`HB-05`):** Added `HaybaleCompatibilityManager#canDispatchToGlobalTick()` / `tryDispatchToGlobalTick(...)` and `0007-HB-05-Global-Tick-World-Time-and-Weather-Bridge.patch` so off-global calls to void `CraftWorld` time and weather setters (`setTime`, `setFullTime`, `setStorm`, `setThundering`, `setWeatherDuration`, `setThunderDuration`, `setClearWeatherDuration`) eagerly validate arguments and safely dispatch onto the global tick thread via `RegionizedServer#addTask` when compatibility is enabled (zero overhead on the global tick path; strict `ensureGlobalTickThread` preserved when disabled).
- **Legacy Entity/Player Teleport Async Bridge (`HB-05`):** Added `HaybaleCompatibilityManager#shouldBridgeLegacyTeleport()` / `resolveLegacyTeleportFuture(...)` and `0008-HB-05-Legacy-Entity-Teleport-Async-Bridge.patch` so legacy synchronous `CraftEntity#teleport` and `CraftPlayer#teleport` calls safely delegate to Folia/Canvas `teleportAsync(...)` without blocking a tick thread (preserving alive/valid/connection/cross-world-vehicle preconditions and retaining strict `UnsupportedOperationException` + `UNSUPPORTED_API` attribution when disabled).

---

## [26.3-2] - 2026-12-12

### Added
- **Unsupported API Failure Attribution (`HB-06`):** Added zero-happy-path-overhead `HaybaleFailureAttribution.recordUnsupportedApi(...)` hooks on Folia/Canvas `UnsupportedOperationException` error paths (`CraftEntity#teleport0`, `CraftPlayer#teleport0`, `CraftServer#unloadWorld`, `CraftServer#reload`, `CraftServer#reloadData`, `CraftServer#restart`, `CraftServer#dispatchCommand` unsupported senders, `CraftServer#getTPS`/`getAverageTickTime` off-region fallback, all 13 `CraftServerTickManager` methods, `CraftWorld#getTickableTileEntityCount`, and `PaperDatapack#setEnabled`) plus unattributed `UNSUPPORTED_API` telemetry tracking in `HaybaleCompatibilityRegistry` and `/haybale diagnostics`.
- **Post-Enable Startup Summary & Counter Reset (`HB-06`):** Added a post-enable startup compatibility summary log line at the end of `CraftServer#enablePlugins(POSTWORLD)` and `/haybale compatibility clear` (permission `haybale.command.compatibility.clear`) to reset recorded runtime failure counters and samples without restarting or discarding plugin evaluations.

---

## [26.3-1] - 2026-12-12

### Added
- **Haybale Branding & CLI (`HB-01`):** Added `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) preserving Paper/Folia/Canvas brand compatibility, Paper-style JAR output (`haybale-<mcVersion>-<build|dev>.jar`), `HaybaleVersionFetcher`, separated bStats metrics (`Haybale`), and `/haybale` command tree (`version`, `compatibility`, `compatibility plugins`, `compatibility inspect <plugin>`, `compatibility reload`, `diagnostics`).
- **Compatibility Framework & Policy (`HB-02`):** Added early-startup `config/haybale.yml` loader (`SafeConstructor`) with zero-config defaults (`enabled: true`, `plugin-loading.mode: ALLOW_UNMARKED`, `legacy-async-bridge: true`, `legacy-sync-mode: CALLER_REGION_OR_GLOBAL`), `strictFallback()` lockdown on corrupt/malformed YAML, deterministic policy evaluator, and thread-safe `HaybaleCompatibilityRegistry`.
- **Plugin Loading Compatibility (`HB-03`):** Added `HaybalePluginLoadGate` across `PaperPluginProviderFactory`, `SpigotPluginProviderFactory`, and `CraftMagicNumbers#checkSupported`, supporting `STRICT`, `EXPERIMENTAL`, and `ALLOW_UNMARKED` modes, `blocked-plugins` (including `provides` aliases), experimental warnings, and strictly honest `PluginMeta#isFoliaSupported()`.
- **Legacy Scheduler Compatibility (`HB-04`):** Added `HaybaleLegacySchedulerBridge` wired into `CraftScheduler` and `PaperPluginInstanceManager#disablePlugin` with safe `FoliaAsyncScheduler` bridging and 5 sync policies (`REJECT`, `CALLER_REGION_OR_REJECT`, `CALLER_REGION_OR_EXPLICIT_GLOBAL`, `CALLER_REGION_OR_GLOBAL`, `EXPLICIT_GLOBAL_ONLY`).
- **Paper/Bukkit API Compatibility (`HB-05`):** Hardened `MetadataStoreBase` multi-region synchronization, atomic `PermissibleBase` snapshots with Folia-scheduled timed attachments, strict region/entity ownership in `CraftServer#dispatchCommand`, real region/global nanosecond samples in `CraftServer#getTickTimes()`, and safe off-region `getTPS()` / `getAverageTickTime()` fallback.
- **Compatibility Diagnostics (`HB-06`):** Added `HaybaleFailureAttribution` error-path hooks on `TickThread`, `RegionizedServer#ensureGlobalTickThread`, and `PaperEventManager`.

### Changed
- Forked from `CraftCanvasMC/Canvas` (`upstream/main` @ `7b8da22c`, Minecraft `26.3`, Java 25, Gradle `9.9.3`, Weaver `2.5.3`) while keeping all upstream Canvas `base/`, `files/`, and `sources/` patches untouched.
