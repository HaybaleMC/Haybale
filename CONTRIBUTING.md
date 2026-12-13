# Contributing to Haybale

Thanks for helping improve **Haybale**! Before opening a pull request, please read [docs/DEVELOPMENT_GUIDELINES.md](docs/DEVELOPMENT_GUIDELINES.md) for the full patch, build, and release workflow, or join our [Discord](https://discord.gg/hZAaKgrHAW) to discuss ideas first.

## Non-Negotiable Architecture Rules

1. **Preserve region threading:** Never disable or weaken `TickThread` or `RegionizedServer` ownership guards.
2. **No silent unsafe access:** Never silently permit unsafe cross-region entity, chunk, or block mutations.
3. **Keep metadata honest:** `PluginMeta#isFoliaSupported()` must remain strictly honest (`false` for unmarked plugins), and `blocked-plugins` + `strictFallback()` must remain enforced.
4. **Stay isolated from upstream Canvas:**
   - Place new Haybale code under `canvas-server/src/main/java/io/haybale/haybale/...`.
   - Keep hooks into Paper/Minecraft minimal and isolated inside `features/` Weaver patches.
   - **Never modify upstream Canvas `base/`, `files/`, or `sources/` patches.**

## Pull Request Checklist

- Create a focused topic branch (`feat/<slug>`, `fix/<slug>`, `perf/<slug>`, `docs/<slug>`, `test/<slug>`).
- Keep diffs minimal, formatted to match surrounding code, and free of unrelated refactors or build/tool clutter.
- Rebuild Weaver feature patches cleanly (use `--max-workers=1` on Windows):
  ```bash
  ./gradlew :canvas-server:rebuildAllServerFeaturePatches --max-workers=1
  ```
- Add or update unit tests (`@Tag("Haybale")` under `canvas-server/src/test/java/io/haybale/haybale/`) and verify:
  ```bash
  ./gradlew :canvas-api:test
  ./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"
  ```
- For runtime, scheduling, or plugin-loading changes, also verify the live multi-region integration suite (`scripts/run-integration-tests.ps1`).
- Describe clearly in your PR what changed, why it is needed, and how it was tested.
- Update `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md) when adding user-visible features or fixes.
