# Haybale Experimental Release Notes (HB-00 through HB-09)

- **Project:** Haybale
- **Upstream Baseline:** `CraftCanvasMC/Canvas` (`upstream/main` @ `7b8da22c`)
- **Minecraft / API Target:** `26.3` (Paper `d03ab77e914d61aa060b81646b40ac4221391ba9`)
- **Toolchain:** Java 25, Gradle 9.9.3, Weaver 2.5.3
- **License:** GPL-3.0 (preserving all upstream notices in `canvas-server/src/main/resources/META-INF/licenses/`)

---

## Summary of Implemented Milestones

| Milestone | Scope | Verification |
| :--- | :--- | :--- |
| **HB-00** | Full Canvas repository audit, Weaver pipeline analysis, scheduler/threading call-flow audit, baseline build | Baseline `applyAllPatches`, `:canvas-api:test` (481/481), `createPaperclipJar`, upstream `ShapelessRecipeMatchTest` baseline recorded |
| **HB-01** | `ServerBuildInfo.BRAND_HAYBALE_ID` (`peyaj:haybale`) preserving Paper/Folia/Canvas brand compatibility, manifest rebrand, `HaybaleVersionFetcher`, bStats separation, `/haybale version` | `HaybaleBrandingTest` (3/3), verified `MANIFEST.MF` |
| **HB-02** | Standalone `config/haybale.yml` loader (`SafeConstructor`), strict defaults, deterministic policy evaluator, lock-free `HaybaleCompatibilityRegistry`, early `Main.java` init before `PluginInitializerManager.load` | `HaybaleCompatibilityPolicyTest` (6/6) |
| **HB-03** | `HaybalePluginLoadGate` wired into `PaperPluginProviderFactory` & `SpigotPluginProviderFactory` (honest `isFoliaSupported()`, explicit `blocked-plugins` + `provides` checks, `EXPERIMENTAL` allowlist warnings, normal metadata validation & dependency ordering) | `HaybalePluginLoadingTest` (5/5) |
| **HB-04** | `HaybaleLegacySchedulerBridge` wired into `CraftScheduler` & `PaperPluginInstanceManager#disablePlugin` (safe async bridge to `FoliaAsyncScheduler`, ownership-aware sync policies `REJECT` / `CALLER_REGION_OR_REJECT` / `EXPLICIT_GLOBAL_ONLY`, safe cancellation) | `HaybaleLegacySchedulerBridgeTest` (5/5) |
| **HB-05** | `MetadataStoreBase` `WeakHashMap` multi-region synchronization; `PermissibleBase` atomic snapshot publication & Folia-scheduled timed attachments; `CraftServer#dispatchCommand` ownership checks for `BlockCommandSender`, `ProxiedCommandSender`, `RemoteConsoleCommandSender`; safe off-region `getTPS()`/`getAverageTickTime()` fallback when compat enabled | `HaybaleApiCompatibilityTest` (2/2), `:canvas-api:test` (481/481) |
| **HB-06** | `HaybaleFailureAttribution` (`StackWalker` + `ConfiguredPluginClassLoader`) wired on `TickThread` & `PaperEventManager` error paths only; `/haybale compatibility`, `/haybale compatibility plugins`, `/haybale compatibility inspect <plugin>`, `/haybale diagnostics` | `HaybaleDiagnosticsTest` (3/3) |
| **HB-07** | Auto-discovered `haybale-compat-test-plugin` + `haybale-legacy-test-plugin`, `scripts/run-integration-tests.ps1`, `docs/COMPATIBILITY_MATRIX.md` | 10/10 live multi-region Paperclip integration checks (`T01`–`T11`) passed, exit code `0` |
| **HB-08** | Pure Paper/Folia `haybale-benchmark-plugin`, `scripts/run-benchmarks.ps1`, 3-way comparison (Original Canvas vs. Haybale disabled vs. Haybale enabled), `docs/BENCHMARKS.md` | Zero tick-loop/GC regression; active-region verification: `20.000 TPS`, `0.201 ms` MSPT, `0` GC pauses |
| **HB-09** | Updated `README.md`, experimental release notes, license & patch-ownership audit, full rebuild & final verification | Verified clean Weaver patch stack, unit tests, Paperclip JAR, and live integration run |

---

## Haybale Patch Inventory & Ownership Classification

All upstream Canvas `base/`, `files/`, and `sources/` patches remain **100% untouched**. Every Haybale modification is isolated as a dedicated `Haybale-owned` feature patch (plus the `canvas-server` manifest single-file patch):

- `canvas-api/paper-patches/features/0001-HB-01-Haybale-Branding-and-Version-Identification.patch` (`ServerBuildInfo.java`)
- `canvas-api/paper-patches/features/0002-HB-05-Paper-and-Bukkit-API-Compatibility-Improvement.patch` (`MetadataStoreBase.java`, `PermissibleBase.java`)
- `canvas-server/minecraft-patches/features/0006-HB-01-Haybale-Branding-and-Version-Identification.patch` (`Commands.java`)
- `canvas-server/minecraft-patches/features/0007-HB-02-Compatibility-Framework-and-Policy.patch` (`Main.java`)
- `canvas-server/paper-patches/features/0002-HB-01-Haybale-Branding-and-Version-Identification.patch` (`ServerBuildInfoImpl.java`, `PaperServerInternalAPIBridge.java`, `Metrics.java`)
- `canvas-server/paper-patches/features/0003-HB-03-Plugin-Loading-Compatibility.patch` (`PaperPluginProviderFactory.java`, `SpigotPluginProviderFactory.java`)
- `canvas-server/paper-patches/features/0004-HB-04-Legacy-Scheduler-Compatibility.patch` (`CraftScheduler.java`, `PaperPluginInstanceManager.java`)
- `canvas-server/paper-patches/features/0005-HB-05-Paper-and-Bukkit-API-Compatibility-Improvement.patch` (`CraftServer.java`)
- `canvas-server/paper-patches/features/0006-HB-06-Compatibility-Diagnostics.patch` (`TickThread.java`, `PaperEventManager.java`)
- `canvas-server/build.gradle.kts.patch` (manifest branding attributes)

---

## Known Limitations (Experimental Release)

1. **Upstream Pre-Existing Unit Test Failure:** `io.papermc.paper.inventory.recipe.ShapelessRecipeMatchTest#predicate_plusRegular_renamedSatisfiesPredicateOnly()` fails on untouched upstream Canvas `7b8da22c` due to Canvas's Pufferfish patch (`CraftShapelessRecipe.java.patch`).
2. **Inherently Single-Threaded APIs:** `Entity#teleport`, `Server#reload`, `Server#reloadData`, `Server#unloadWorld`, and `ServerTickManager` remain intentionally unsupported with `UnsupportedOperationException`; plugins must use Folia/Canvas async/region APIs (`teleportAsync`, `unloadWorldAsync`, `getRegionThreadingTickRateManager()`).
3. **External Third-Party Plugins:** Except for bundled `spark`, third-party plugins (LuckPerms, Geyser, Floodgate, ViaVersion, WorldEdit, WorldGuard, EssentialsX, PlaceholderAPI, TAB, CoreProtect, ProtocolLib) remain `PENDING_EXTERNAL_TEST` until verified with MC 26.3 JARs under multi-region workloads.
4. **Windows Patch Rebuilds:** Use `--max-workers=1` when invoking multiple Weaver rebuild tasks in a single Gradle command to prevent concurrent `.git/index.lock` contention.
