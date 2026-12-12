# Changelog

All notable changes to **Haybale** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and release tags follow Paper style `v<mcVersion>-<build>` (for example, `v26.3-1` → `haybale-26.3-1.jar`).

---

## [Unreleased]

---

## [26.3-2] - 2026-12-12

### Added
- **Unsupported API Failure Attribution (`HB-06`):** Added zero-happy-path-overhead `HaybaleFailureAttribution.recordUnsupportedApi(...)` hooks on Folia/Canvas `UnsupportedOperationException` error paths (`CraftEntity#teleport0`, `CraftPlayer#teleport0`, `CraftServer#unloadWorld`, `CraftServer#reload`, `CraftServer#reloadData`, `CraftServer#restart`, `CraftServer#dispatchCommand` unsupported senders, `CraftServer#getTPS`/`getAverageTickTime` off-region fallback, all 13 `CraftServerTickManager` methods backing `CraftServer#getServerTickManager()`, `CraftWorld#getTickableTileEntityCount`, and `PaperDatapack#setEnabled`) plus unattributed `UNSUPPORTED_API` telemetry tracking in `HaybaleCompatibilityRegistry` and `/haybale diagnostics`. (`CraftServer#createWorld` remains supported by Canvas and guarded on global/startup tick via `TickGuard` / `RegionizedServer#ensureGlobalTickThread`.)
- **Post-Enable Startup Summary & Counter Reset (`HB-06`):** Added a post-enable startup compatibility summary log line emitted at the end of `CraftServer#enablePlugins(POSTWORLD)` and `/haybale compatibility clear` (permission `haybale.command.compatibility.clear`) to reset recorded runtime failure counters and samples without restarting or discarding plugin evaluations.
- **Diagnostics & Live Integration Coverage:** Expanded `HaybaleDiagnosticsTest` (30 total unit tests in `HaybaleTestSuite`) and added `T10B_UNSUPPORTED_API_ATTRIBUTION_AND_CLEAR` plus startup summary log verification to the live integration suite (`scripts/run-integration-tests.ps1`).

---

## [26.3-1] - 2026-12-12

### Added
- **Haybale Branding & CLI (`HB-01`):** Added `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) preserving Paper/Folia/Canvas brand compatibility, Paper-style JAR output (`haybale-<mcVersion>-<build|dev>.jar`), `HaybaleVersionFetcher`, separated bStats metrics (`Haybale`), Haybale SVG logo (`assets/Haybale.svg`), and `/haybale` command tree (`version`, `compatibility`, `compatibility plugins`, `compatibility inspect <plugin>`, `compatibility reload`, `diagnostics`).
- **Compatibility Framework & Policy (`HB-02`):** Added early-startup `config/haybale.yml` loader (`SafeConstructor`) with zero-config defaults (`enabled: true`, `plugin-loading.mode: ALLOW_UNMARKED`, `legacy-async-bridge: true`, `legacy-sync-mode: CALLER_REGION_OR_GLOBAL`), `strictFallback()` lockdown on corrupt/malformed YAML, deterministic policy evaluator, and thread-safe `HaybaleCompatibilityRegistry`.
- **Plugin Loading Compatibility (`HB-03`):** Added `HaybalePluginLoadGate` across `PaperPluginProviderFactory`, `SpigotPluginProviderFactory`, and `CraftMagicNumbers#checkSupported`, supporting `STRICT`, `EXPERIMENTAL`, and `ALLOW_UNMARKED` modes, `blocked-plugins` (including `provides` aliases), experimental warnings, and strictly honest `PluginMeta#isFoliaSupported()`.
- **Legacy Scheduler Compatibility (`HB-04`):** Added `HaybaleLegacySchedulerBridge` wired into `CraftScheduler` and `PaperPluginInstanceManager#disablePlugin` with safe `FoliaAsyncScheduler` bridging and 5 sync policies (`REJECT`, `CALLER_REGION_OR_REJECT`, `CALLER_REGION_OR_EXPLICIT_GLOBAL`, `CALLER_REGION_OR_GLOBAL`, `EXPLICIT_GLOBAL_ONLY`).
- **Paper/Bukkit API Compatibility (`HB-05`):** Hardened `MetadataStoreBase` multi-region synchronization, atomic `PermissibleBase` snapshots with Folia-scheduled timed attachments, strict region/entity ownership in `CraftServer#dispatchCommand`, real region/global nanosecond samples in `CraftServer#getTickTimes()`, and safe off-region `getTPS()` / `getAverageTickTime()` fallback.
- **Compatibility Diagnostics (`HB-06`):** Added `HaybaleFailureAttribution` error-path hooks on `TickThread`, `RegionizedServer#ensureGlobalTickThread`, and `PaperEventManager`.
- **Testing, Benchmarks & CI:** Added `HaybaleTestSuite` (28 unit tests), live multi-region integration suite (`scripts/run-integration-tests.ps1`), multi-region benchmark harness (`scripts/run-benchmarks.ps1`), GitHub Actions CI & automated Paper-style release workflow (`.github/workflows/haybale-ci-release.yml`), and full documentation under `docs/`.

### Changed
- Forked from `CraftCanvasMC/Canvas` (`upstream/main` @ `7b8da22c`, Minecraft `26.3`, Java 25, Gradle `9.9.3`, Weaver `2.5.3`) while keeping all upstream Canvas `base/`, `files/`, and `sources/` patches untouched.
