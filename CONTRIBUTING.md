# Contributing to Haybale

Thanks for helping out! Before opening a pull request, read [docs/DEVELOPMENT_GUIDELINES.md](docs/DEVELOPMENT_GUIDELINES.md) or drop by [Discord](https://discord.gg/hZAaKgrHAW) to talk through your change.

## Core Rules

1. **Keep thread checks intact:** Never disable or weaken `TickThread` or `RegionizedServer` checks.
2. **No unsafe cross-region access:** Never allow silent cross-region entity, chunk, or block edits.
3. **Keep plugin flags honest:** `PluginMeta#isFoliaSupported()` must stay `false` for unmarked plugins, and `blocked-plugins` / `strictFallback()` must stay enforced.
4. **Keep Haybale isolated from Canvas:**
   - Put Haybale classes in `canvas-server/src/main/java/io/haybale/haybale/...`.
   - Keep hooks in Paper/Minecraft small and inside `features/` patches.
   - **Never edit upstream Canvas `base/`, `files/`, or `sources/` patches.**

## Pull Request Checklist

- Branch off `main` (`feat/<name>`, `fix/<name>`, `perf/<name>`, `docs/<name>`, `test/<name>`).
- Keep diffs small and focused.
- Rebuild patches cleanly (pass `--max-workers=1` on Windows):
  ```bash
  ./gradlew :canvas-server:rebuildAllServerFeaturePatches --max-workers=1
  ```
- Add or update tests (`@Tag("Haybale")` in `canvas-server/src/test/java/io/haybale/haybale/`) and run:
  ```bash
  ./gradlew :canvas-api:test
  ./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"
  ```
- If you changed runtime, scheduler, or plugin-loading code, run the live test suite (`scripts/run-integration-tests.ps1` or `scripts/run-integration-tests.sh`).
- Explain what you changed and how you tested it in your PR.
- Add user-facing server changes under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md).
