<p align="center">
  <img src="assets/Haybale.svg" alt="Haybale" width="220" />
</p>

<h1 align="center">Haybale</h1>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL-3.0" /></a>
</p>

**Haybale** is an experimental, region-threaded Minecraft server fork of [Canvas](https://github.com/CraftCanvasMC/Canvas) (built on **Folia** and **Paper**) designed to improve practical compatibility with traditional Paper/Bukkit plugins **without** weakening Canvas's region-threading architecture, thread-ownership guards, stability fixes, or performance characteristics.

> **Status: Experimental.** Haybale is **not** a single-threaded Paper drop-in replacement. Correctness and server stability always take priority over plugin compatibility.

---

## Core Engineering Principles

- **Region Threading Preserved:** Canvas's regionizer, pluggable region schedulers (`AFFINITY`, `EDF`, `WORK_STEALING`), and stability patches remain intact.
- **No Safety Bypass:** Folia/Canvas `TickThread` and `RegionizedServer` ownership checks are never disabled, and unsafe cross-region entity/chunk/block access is never silently permitted.
- **Honest Metadata:** Loading an unmarked plugin never mutates `PluginMeta#isFoliaSupported()`.
- **Ownership-First Scheduling:** Legacy synchronous `BukkitScheduler` tasks stay on the caller's concrete region when scheduled from a region thread (events/commands) and only fall back to `GlobalRegionScheduler` off-region per policy.
- **Upstream-Isolated Patches:** All Haybale modifications live in `io.haybale.haybale.*` and isolated Weaver feature patches on top of untouched Canvas base/file/source patches.

---

## Configuration (`config/haybale.yml`)

Haybale loads `config/haybale.yml` during early server startup **before** `PluginInitializerManager.load(options)`. Out of the box, compatibility mode is enabled with zero-config plugin loading (`ALLOW_UNMARKED`) and caller-region-first scheduling (`CALLER_REGION_OR_GLOBAL`), while keeping `TickThread` guards, `blocked-plugins`, honest `isFoliaSupported()`, and `strictFallback()` on corrupt YAML fully enforced:

```yaml
compatibility:
  enabled: true

  plugin-loading:
    # STRICT: Only plugins declaring folia-supported or canvas-supported may load.
    # EXPERIMENTAL: Also permits unmarked plugins explicitly listed in approved-unmarked-plugins.
    # ALLOW_UNMARKED: Permits unmarked plugins to load automatically without listing them below (unless blocked).
    mode: ALLOW_UNMARKED
    approved-unmarked-plugins: []
    blocked-plugins: []
    warn-on-experimental-load: true

  scheduler:
    # Bridge legacy BukkitScheduler async APIs to FoliaAsyncScheduler when compatibility.enabled is true.
    legacy-async-bridge: true
    # REJECT | CALLER_REGION_OR_REJECT | CALLER_REGION_OR_EXPLICIT_GLOBAL | CALLER_REGION_OR_GLOBAL | EXPLICIT_GLOBAL_ONLY
    legacy-sync-mode: CALLER_REGION_OR_GLOBAL
    global-sync-approved-plugins: []

  diagnostics:
    record-runtime-failures: true
    max-failure-samples-per-plugin: 25
```

---

## Commands

All Haybale commands live under `/haybale` (permission `haybale.command.<subcommand>`, defaulting to admin/op). Upstream `/canvas` commands remain untouched.

| Command | Description |
| :--- | :--- |
| `/haybale version` | Displays Haybale build metadata, Minecraft version, upstream Canvas/Folia foundation, and JVM/system info. |
| `/haybale compatibility` | Summarizes active compatibility policy, plugin status counts, and runtime failure totals. |
| `/haybale compatibility plugins` | Lists every evaluated plugin with its classification (`DECLARED_FOLIA_SUPPORTED`, `EXPERIMENTAL_APPROVED`, `VERIFIED_COMPATIBLE`, `KNOWN_INCOMPATIBLE`, `REJECTED_UNMARKED`) and failure count. |
| `/haybale compatibility inspect <plugin>` | Shows detailed policy metadata, categorized failure counts (`thread`, `scheduler`, `api`, `events`), and recent bounded failure samples. |
| `/haybale compatibility reload` | Reloads `config/haybale.yml` at runtime (scheduler/diagnostics take effect immediately; invalid YAML keeps the active policy). |
| `/haybale compatibility clear` | Resets all recorded runtime failure counters and samples without restarting (preserves plugin evaluations and active policy; permission `haybale.command.compatibility.clear`). |
| `/haybale diagnostics` | Reports active region scheduler backend, heap/CPU usage, categorized runtime failures, and top failing plugins. |

---

## Building & Testing from Source

**Requirements:**
- **Java 25** (JDK 25+)
- **Git** configured with `user.name` and `user.email`
- **Windows developers:** enable long paths before applying patches:
  ```powershell
  git config --global core.longpaths true
  ```

### Common Commands

```bash
# 1. Apply all upstream Paper, Canvas, and Haybale Weaver patches
./gradlew applyAllPatches

# 2. Build the runnable server JAR (canvas-server/build/libs/haybale-<mcVersion>-dev.jar or haybale-<mcVersion>-<BUILD_NUMBER>.jar)
./gradlew createPaperclipJar

# 3. Run API tests and Haybale unit test suite
./gradlew :canvas-api:test
./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"

# 4. Rebuild Haybale Weaver feature patches cleanly (use --max-workers=1 to avoid Git index.lock races)
./gradlew rebuildPaperApiFeaturePatches :canvas-server:rebuildAllServerFeaturePatches rebuildPaperSingleFilePatches --max-workers=1
```

### Live Integration Tests & Benchmarks

```powershell
# Run live multi-region integration suite
.\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1

# Run multi-region performance benchmarks
.\gradlew.bat createPaperclipJar :haybale-benchmark-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-disabled"
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-enabled" -EnableCompat
```

---

## Updating Upstream Canvas

Keep the `upstream` remote pointing to `https://github.com/CraftCanvasMC/Canvas.git`:

1. `git fetch upstream`
2. Inspect upstream changes and rebase/merge onto the active Canvas branch.
3. Run `./gradlew applyAllPatches` and resolve any conflicts in Haybale's isolated `features/` patches (all upstream Canvas base/file/source patches remain unmodified).
4. Rebuild patches with `--max-workers=1`, run `:canvas-api:test`, `HaybaleTestSuite`, `scripts/run-integration-tests.ps1`, and `scripts/run-benchmarks.ps1`.

---

## Documentation

- [Development, Patch & Release Guidelines](docs/DEVELOPMENT_GUIDELINES.md)
- [Changelog](CHANGELOG.md)
- [Compatibility & Integration Testing Matrix](docs/COMPATIBILITY_MATRIX.md)
- [Performance Benchmark Report](docs/BENCHMARKS.md)
- [Experimental Release Notes](docs/RELEASE_NOTES_EXPERIMENTAL.md)

---

## Licenses & Upstream Acknowledgements

Haybale is licensed under the **[GNU General Public License v3.0](LICENSE)** and preserves all upstream copyright and licensing notices from **CanvasMC**, **Folia**, **Paper**, **Luminol**, **Leaf**, **Lithium**, **Purpur**, and **C2ME** (located in `canvas-server/src/main/resources/META-INF/licenses/`).
