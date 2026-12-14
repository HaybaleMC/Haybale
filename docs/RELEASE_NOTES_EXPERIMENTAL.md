# Architecture & Patch Overview

- **Project:** Haybale
- **Upstream Canvas:** `CraftCanvasMC/Canvas` (`upstream/main` @ `0cb80d2c`)
- **Minecraft / Paper:** `26.3` (Paper `1f0289c0fb4ee09305f07053638e58b2a015975c`)
- **Toolchain:** Java 25, Gradle 9.9.3, Weaver 2.5.3
- **License:** GPL-3.0 (upstream notices kept in `canvas-server/src/main/resources/META-INF/licenses/`)
- **Releases:** [CHANGELOG.md](../CHANGELOG.md) and [GitHub Releases](https://github.com/HaybaleMC/Haybale/releases)

---

## What Haybale Adds

| Area | Summary | Tests |
| :--- | :--- | :--- |
| **Branding & `/ver`** | `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) with Paper/Folia/Canvas compatibility, `haybale-<mc>-<build>.jar` naming, `HaybaleVersionFetcher` (CPU model + cached GitHub update check), separate bStats, `/haybale version`. | `HaybaleBrandingTest` (4/4) |
| **Compatibility Config** | Standalone `config/haybale.yml` loaded before plugins, `ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL` defaults, per-bridge toggles, `blocked-plugins`, and `strictFallback()` on broken YAML. | `HaybaleCompatibilityPolicyTest` (6/6) |
| **Plugin Loading** | `HaybalePluginLoadGate` in Paper/Spigot loaders and `CraftMagicNumbers#checkSupported`. Never spoofs `isFoliaSupported()`. | `HaybalePluginLoadingTest` (6/6) |
| **Legacy Scheduler** | `HaybaleLegacySchedulerBridge` in `CraftScheduler` and plugin disable cleanup (async tasks to `FoliaAsyncScheduler`, 5 sync modes, clean cancellation). | `HaybaleLegacySchedulerBridgeTest` (7/7) |
| **Paper / Bukkit Bridges** | Thread-safe `MetadataStoreBase` and `PermissibleBase` (+ Folia timed attachments), strict `dispatchCommand`, real `getTickTimes()` + off-region TPS fallback, global-tick world time/weather/settings dispatch, and non-blocking `teleport` -> `teleportAsync`. | `HaybaleApiCompatibilityTest` (4/4), `:canvas-api:test` |
| **Diagnostics & Commands** | Error-path plugin tracking on `TickThread`, `RegionizedServer`, `PaperEventManager`, and UOE stubs; startup summary; per-bridge hit counters; `/haybale compatibility` (`plugins`, `inspect`, `reload`, `clear`) and `/haybale diagnostics` (`report`). | `HaybaleDiagnosticsTest` (7/7) |
| **Live Integration & Benchmarks** | Automated 12-check multi-region Paperclip test suite (`scripts/run-integration-tests.*`) and 3-way benchmark plugin (`scripts/run-benchmarks.ps1`). | 12/12 live checks, [BENCHMARKS.md](BENCHMARKS.md) |

---

## Haybale Patch List

All upstream Canvas `base/`, `files/`, and `sources/` patches are untouched. Haybale hooks live only in these files:

- `canvas-api/paper-patches/features/0001-HB-01-Haybale-Branding-and-Version-Identification.patch` (`ServerBuildInfo.java`)
- `canvas-api/paper-patches/features/0002-HB-05-Paper-and-Bukkit-API-Compatibility-Improvement.patch` (`MetadataStoreBase.java`, `PermissibleBase.java`)
- `canvas-server/minecraft-patches/features/0006-HB-01-Haybale-Branding-and-Version-Identification.patch` (`Commands.java`)
- `canvas-server/minecraft-patches/features/0007-HB-02-Compatibility-Framework-and-Policy.patch` (`Main.java`)
- `canvas-server/minecraft-patches/features/0008-HB-06-Compatibility-Diagnostics.patch` (`RegionizedServer.java`)
- `canvas-server/paper-patches/features/0002-HB-01-Haybale-Branding-and-Version-Identification.patch` (`ServerBuildInfoImpl.java`, `PaperServerInternalAPIBridge.java`, `Metrics.java`)
- `canvas-server/paper-patches/features/0003-HB-03-Plugin-Loading-Compatibility.patch` (`PaperPluginProviderFactory.java`, `SpigotPluginProviderFactory.java`, `CraftMagicNumbers.java`)
- `canvas-server/paper-patches/features/0004-HB-04-Legacy-Scheduler-Compatibility.patch` (`CraftScheduler.java`, `PaperPluginInstanceManager.java`)
- `canvas-server/paper-patches/features/0005-HB-05-Paper-and-Bukkit-API-Compatibility-Improvement.patch` (`CraftServer.java`)
- `canvas-server/paper-patches/features/0006-HB-06-Compatibility-Diagnostics.patch` (`TickThread.java`, `PaperEventManager.java`, `CraftServer.java`, `CraftServerTickManager.java`, `CraftEntity.java`, `CraftPlayer.java`, `CraftWorld.java`, `PaperDatapack.java`)
- `canvas-server/paper-patches/features/0007-HB-05-Global-Tick-World-Time-and-Weather-Bridge.patch` (`CraftWorld.java`)
- `canvas-server/paper-patches/features/0008-HB-05-Legacy-Entity-Teleport-Async-Bridge.patch` (`CraftEntity.java`, `CraftPlayer.java`)
- `canvas-server/paper-patches/features/0009-HB-05-Configurable-Off-Region-TPS-Fallback.patch` (`CraftServer.java`)
- `canvas-server/paper-patches/features/0010-HB-05-Global-Tick-World-Settings-Bridge.patch` (`CraftWorld.java`)
- `canvas-server/paper-patches/features/0011-HB-05-Global-Tick-Console-Command-Dispatch-Bridge.patch` (`CraftServer.java`)
- `canvas-server/paper-patches/features/0012-HB-01-bStats-Compatibility-Mode-Chart.patch` (`Metrics.java`)
- `canvas-server/paper-patches/features/0013-HB-06-Remaining-Unsupported-API-Attribution.patch` (`MCUtil.java`, `SparksFly.java`)
- `canvas-server/build.gradle.kts.patch` (manifest branding, reproducible `Build-Time`, Paper-style JAR name)

---

## Known Notes

1. **Upstream test failure:** `ShapelessRecipeMatchTest#predicate_plusRegular_renamedSatisfiesPredicateOnly()` already fails on upstream Canvas due to Canvas's `CraftShapelessRecipe.java.patch`.
2. **Unsupported APIs:** `Server#reload`, `Server#reloadData`, `Server#restart`, `Server#unloadWorld`, `PaperDatapack#setEnabled`, `CraftWorld#getTickableTileEntityCount`, and `CraftServerTickManager` stay blocked with `UnsupportedOperationException` and feed `UNSUPPORTED_API` counters.
3. **Plugin status:** Tracked per build in [COMPATIBILITY_MATRIX.md](COMPATIBILITY_MATRIX.md).
4. **Windows builds:** Always use `--max-workers=1` when rebuilding Weaver patches on Windows.
