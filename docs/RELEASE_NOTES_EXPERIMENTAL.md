# Haybale Architecture & Patch Inventory

- **Project:** Haybale
- **Upstream Baseline:** `CraftCanvasMC/Canvas` (`upstream/main` @ `7b8da22c`)
- **Minecraft / API Target:** `26.3` (Paper `d03ab77e914d61aa060b81646b40ac4221391ba9`)
- **Toolchain:** Java 25, Gradle 9.9.3, Weaver 2.5.3
- **License:** GPL-3.0 (preserving all upstream notices in `canvas-server/src/main/resources/META-INF/licenses/`)
- **Release History:** See [CHANGELOG.md](../CHANGELOG.md) and [GitHub Releases](https://github.com/HaybaleMC/Haybale/releases) (`v26.3-1`+)

---

## Implemented Milestones

| Milestone | Scope | Verification |
| :--- | :--- | :--- |
| **HB-00** | Full Canvas repository audit, Weaver pipeline analysis, scheduler/threading call-flow audit, baseline build | Baseline `applyAllPatches`, `:canvas-api:test` (481/481), `createPaperclipJar` |
| **HB-01** | `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) preserving Paper/Folia/Canvas brand compatibility, Paper-style JAR naming (`haybale-<mcVersion>-<build|dev>.jar`), `HaybaleVersionFetcher`, bStats separation, `/haybale version` | `HaybaleBrandingTest` (3/3), verified `MANIFEST.MF` |
| **HB-02** | Standalone `config/haybale.yml` loader (`SafeConstructor`), zero-config defaults (`ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL`), `strictFallback()` lockdown on malformed YAML, deterministic policy evaluator, thread-safe `HaybaleCompatibilityRegistry`, early `Main.java` init | `HaybaleCompatibilityPolicyTest` (6/6) |
| **HB-03** | `HaybalePluginLoadGate` wired into `PaperPluginProviderFactory`, `SpigotPluginProviderFactory`, and `CraftMagicNumbers#checkSupported` (honest `isFoliaSupported()`, `blocked-plugins` + `provides` checks, `STRICT` / `EXPERIMENTAL` / `ALLOW_UNMARKED`) | `HaybalePluginLoadingTest` (6/6) |
| **HB-04** | `HaybaleLegacySchedulerBridge` wired into `CraftScheduler` & `PaperPluginInstanceManager#disablePlugin` (safe async bridge to `FoliaAsyncScheduler`, 5 ownership-aware sync policies, safe cancellation) | `HaybaleLegacySchedulerBridgeTest` (7/7) |
| **HB-05** | Multi-region synchronized `MetadataStoreBase`, atomic `PermissibleBase` snapshots + Folia timed attachments, strict `CraftServer#dispatchCommand` ownership validation, real `getTickTimes()` samples + configurable off-region `getTPS()` / `getAverageTickTime()` fallback, global-tick `CraftWorld` time/weather dispatch bridge, and non-blocking `CraftEntity` / `CraftPlayer` `teleport` -> `teleportAsync` bridge (all per-bridge toggleable in `config/haybale.yml`) | `HaybaleApiCompatibilityTest` (4/4), `:canvas-api:test` (481/481) |
| **HB-06** | Zero-happy-path-overhead `HaybaleFailureAttribution` (`StackWalker` + `ConfiguredPluginClassLoader`) on `TickThread`, `RegionizedServer#ensureGlobalTickThread`, `PaperEventManager`, and Folia/Canvas `UnsupportedOperationException` stubs; post-enable startup compatibility summary; `/haybale compatibility` (`plugins`, `inspect`, `reload`, `clear`) and `/haybale diagnostics` (`report`) | `HaybaleDiagnosticsTest` (7/7) |
| **HB-07** | Auto-discovered `haybale-compat-test-plugin` + `haybale-legacy-test-plugin`, headless Paperclip runners (`scripts/run-integration-tests.ps1` & `scripts/run-integration-tests.sh`), wired into CI, plus [COMPATIBILITY_MATRIX.md](COMPATIBILITY_MATRIX.md) | 12/12 live multi-region Paperclip integration checks (`T01`–`T11`) + startup summary verification |
| **HB-08** | Pure Paper/Folia `haybale-benchmark-plugin`, `scripts/run-benchmarks.ps1`, 3-way comparison (Original Canvas vs. Haybale disabled vs. Haybale enabled), [BENCHMARKS.md](BENCHMARKS.md) | Zero tick-loop/GC regression; active-region verification: `20.000 TPS`, `0.201 ms` MSPT, `0` GC pauses |

---

## Haybale Patch Inventory & Ownership Classification

All upstream Canvas `base/`, `files/`, and `sources/` patches remain **100% untouched**. Every Haybale hook is isolated in a dedicated `Haybale-owned` feature patch (plus `canvas-server/build.gradle.kts.patch` for JAR/manifest branding):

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
- `canvas-server/build.gradle.kts.patch` (manifest branding, reproducible `Build-Time`, & Paper-style JAR output)

---

## Known Boundaries & Technical Notes

1. **Upstream Pre-Existing Unit Test Failure:** `io.papermc.paper.inventory.recipe.ShapelessRecipeMatchTest#predicate_plusRegular_renamedSatisfiesPredicateOnly()` fails on untouched upstream Canvas `7b8da22c` due to Canvas's Pufferfish patch (`CraftShapelessRecipe.java.patch`).
2. **Intentionally Unsupported Single-Threaded APIs:** `Server#reload`, `Server#reloadData`, `Server#restart`, `Server#unloadWorld`, `PaperDatapack#setEnabled`, `CraftWorld#getTickableTileEntityCount`, and `CraftServerTickManager` remain strictly unsupported with `UnsupportedOperationException` and feed `UNSUPPORTED_API` telemetry.
3. **Third-Party Plugin Status:** Tracked live per-build in [docs/COMPATIBILITY_MATRIX.md](COMPATIBILITY_MATRIX.md).
4. **Windows Patch Rebuilds:** Always pass `--max-workers=1` when rebuilding Weaver patches on Windows to avoid `.git/index.lock` races.
