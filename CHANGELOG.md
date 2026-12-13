# Changelog

All notable changes to **Haybale** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and release tags follow Paper style `v<mcVersion>-<build>` (for example, `v26.3-1` → `haybale-26.3-1.jar`).

---

## [Unreleased]

---

## [26.3-4] - 2026-12-13

### Added
- **Per-Bridge Config Toggles (`HB-02` / `HB-05`):** Added optional, backward-compatible `compatibility.bridges` booleans (`legacy-teleport-async`, `global-world-time-weather`, `off-region-tps-fallback`, all defaulting to `true` and hot-reloadable via `/haybale compatibility reload`), isolated patch `0009-HB-05-Configurable-Off-Region-TPS-Fallback.patch`, and bridge status display in `/haybale compatibility`.
- **Diagnostics Support Export (`HB-06`):** Added `/haybale diagnostics report` (permission `haybale.command.diagnostics.report`) to export a paste-ready plain-text diagnostics snapshot asynchronously to `logs/haybale-diagnostics-<timestamp>.txt`.
- **CI Live Multi-Region Integration Runner & Discord Notifications:** Added `scripts/run-integration-tests.sh`, `.github/PULL_REQUEST_TEMPLATE.md`, wired the 12-check live Paperclip integration suite into `.github/workflows/haybale-ci-release.yml`, and added optional secret-backed Discord webhook embeds (`DISCORD_WEBHOOK_URL`) for releases, CI failures, and upstream Canvas syncs.

### Changed
- **Organization Migration (`HaybaleMC`):** Updated repository, manifest `Brand-Website`, `HaybaleVersionFetcher`, README, security policy, issue templates, and docs to `https://github.com/HaybaleMC/Haybale`.
- **Boot Log & Build Timestamp Polish (`HB-01`):** `Build-Time` now uses `BUILD_STARTED_AT` (set in CI) or falls back to the Git commit ISO-8601 timestamp instead of `1970-01-01T00:00:00Z`; skipped CanvasMC's startup build-channel HTTP check in `GlobalConfiguration` when running Haybale to eliminate the `[CanvasMC] Running unknown build channel` warning.
- **Benchmarks:** Refreshed `docs/BENCHMARKS.md` with `v26.3-4` multi-region results (`15.056s`, `~20.00 TPS`, `< 0.4 ms` MSPT, `0` GC pauses).

---

## [26.3-3] - 2026-12-13

### Added
- **Global-Tick World Time & Weather Bridge (`HB-05`):** Added `HaybaleCompatibilityManager#canDispatchToGlobalTick()` / `tryDispatchToGlobalTick(...)` and isolated feature patch `0007-HB-05-Global-Tick-World-Time-and-Weather-Bridge.patch` so off-global calls to void `CraftWorld` time and weather setters (`setTime`, `setFullTime`, `setStorm`, `setThundering`, `setWeatherDuration`, `setThunderDuration`, `setClearWeatherDuration`) eagerly validate arguments and safely dispatch onto the global tick thread via `RegionizedServer#addTask` when `compatibility.enabled` is `true` and region ticking has started (zero overhead on the global tick path; strict `ensureGlobalTickThread` preserved when compatibility is disabled).
- **Legacy Entity/Player Teleport Async Bridge (`HB-05`):** Added `HaybaleCompatibilityManager#shouldBridgeLegacyTeleport()` / `resolveLegacyTeleportFuture(...)` and isolated feature patch `0008-HB-05-Legacy-Entity-Teleport-Async-Bridge.patch` so legacy synchronous `CraftEntity#teleport` and `CraftPlayer#teleport` calls safely delegate to Folia/Canvas `teleportAsync(...)` without ever blocking a tick thread when `compatibility.enabled` is `true` and region ticking has started (preserving alive/valid/connection/cross-world-vehicle preconditions, and retaining strict `UnsupportedOperationException` + `UNSUPPORTED_API` attribution when compatibility is disabled).
- **Automated Upstream Canvas Sync:** Added `.github/workflows/upstream-sync.yml` (weekly + manual dispatch) to check `CraftCanvasMC/Canvas`, preserve Haybale-owned community files on merge, run `applyAllPatches` and unit tests, and open a review PR (or conflict issue).
- **Tests:** Added unit coverage in `HaybaleApiCompatibilityTest` (32 total unit tests in `HaybaleTestSuite`) and live multi-region coverage for legacy cross-region `Entity#teleport` (`T06`) and `T10C_GLOBAL_TICK_TIME_AND_WEATHER_BRIDGE` in `HaybaleCompatTestPlugin` (12 total live checks).

### Changed
- **Repository & Documentation Personalization:** Reworked `README.md`, personalized `CONTRIBUTING.md`, `SECURITY.md`, and `.github/ISSUE_TEMPLATE/*` for Haybale (with Discord `https://discord.gg/hZAaKgrHAW`), updated `docs/COMPATIBILITY_MATRIX.md` with live `26.3-3` plugin test results, and trimmed unused upstream Canvas community files (`DOCS.md`, `REVIEWING.md`, `AI_POLICY.md`, `canvas_title.png`, `.github/FUNDING.yml`, `.github/workflows/test-pr.yml`).

### Fixed
- **CI / Dependency Resolution:** Excluded `io.papermc` and `io.canvasmc` from `mavenCentral()` in `build.gradle.kts` so `paperclip` and `mache` resolve directly from `repo.papermc.io` without hitting Maven Central HTTP `429` rate limits on CI runners, and added retry backoff around Gradle steps in `.github/workflows/haybale-ci-release.yml`.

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
