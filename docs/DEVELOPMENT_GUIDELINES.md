# Development & Release Guide

How to work on Haybale, rebuild patches, sync with upstream Canvas, and cut releases.

---

## 1. Where Code Lives

Haybale forks [Canvas](https://github.com/CraftCanvasMC/Canvas) using Gradle and Weaver. Keep all Haybale changes separate from upstream patches so syncing Canvas stays easy:

- **Haybale code:** `canvas-server/src/main/java/io/haybale/haybale/...`
- **Unit tests:** `canvas-server/src/test/java/io/haybale/haybale/...` (tag classes with `@Tag("Haybale")` and add them to `HaybaleTestSuite`)
- **Test & benchmark plugins:** `haybale-compat-test-plugin/`, `haybale-legacy-test-plugin/`, `haybale-benchmark-plugin/`
- **Haybale patches:** Only inside `features/` folders (plus `canvas-server/build.gradle.kts.patch` for JAR/manifest config):
  - `canvas-api/paper-patches/features/`
  - `canvas-server/paper-patches/features/`
  - `canvas-server/minecraft-patches/features/`
- **Never edit upstream Canvas `base/`, `files/`, or `sources/` patches.**

### Core Rules

1. Keep Canvas's region-threading model and schedulers intact.
2. Never disable or weaken `TickThread` or `RegionizedServer` checks.
3. Never allow silent cross-region entity, chunk, or block edits.
4. Keep `PluginMeta#isFoliaSupported()` honest, enforce `blocked-plugins`, and fall back to `strictFallback()` if `config/haybale.yml` is invalid.
5. Only mark a plugin compatible after testing it live under multi-region load.

---

## 2. Branches & Commits

| Type | Branch | Commit prefix | Example |
| :--- | :--- | :--- | :--- |
| Feature | `feat/<name>` | `feat(<scope>): ...` | `feat(scheduler): add async bridge` |
| Bug fix | `fix/<name>` | `fix(<scope>): ...` | `fix(compat): handle missing provides` |
| Upstream sync | `chore/upstream-<ref>` | `chore(upstream): sync Canvas <sha>` | `chore(upstream): sync Canvas 0cb80d2c` |
| Performance | `perf/<name>` | `perf(<scope>): ...` | `perf(diagnostics): cache cpu model` |
| Docs / Tests | `docs/<name>`, `test/<name>` | `docs:` / `test:` | `docs: update compatibility list` |

Keep commits small and focused. Do not put AI metadata, prompt logs, or AI co-author lines in commits.

---

## 3. Adding a Feature

1. Branch off `main`: `git checkout -b feat/<name>`.
2. Put new logic in `io.haybale.haybale.*` whenever possible.
3. If you need a hook in Paper or Minecraft code, keep it small and put it in its own `features/` patch.
4. Rebuild patches (always pass `--max-workers=1` on Windows to avoid `.git/index.lock` errors):
   ```powershell
   .\gradlew.bat rebuildPaperApiFeaturePatches :canvas-server:rebuildAllServerFeaturePatches rebuildPaperSingleFilePatches --max-workers=1
   ```
5. Add unit tests under `canvas-server/src/test/java/io/haybale/haybale/` (`@Tag("Haybale")`) and register them in `HaybaleTestSuite`.
6. Run tests:
   ```powershell
   .\gradlew.bat :canvas-api:test
   .\gradlew.bat :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"
   ```
7. For runtime, scheduler, or plugin-loading changes, also run the live integration tests:
   ```powershell
   .\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
   powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1
   ```
8. Add server software changes (features, bridges, commands, config, runtime fixes — not CI/docs chores) under `## [Unreleased]` in [CHANGELOG.md](../CHANGELOG.md).
9. Update connected docs and repos whenever user-facing behavior changes:
   - `README.md` & `docs/` in `HaybaleMC/Haybale` (config, commands, tested plugins, Pterodactyl egg if startup/release layout changes).
   - [HaybaleMC/docs](https://github.com/HaybaleMC/docs) (`guide/`, `compatibility/`, `development/`) so the live docs site stays in sync.
   - [HaybaleMC/.github](https://github.com/HaybaleMC/.github) if organization links, repos, or project descriptions change.

---

## 4. Fixing a Bug

1. Branch off `main`: `git checkout -b fix/<name>`.
2. Reproduce the bug and find the root cause first.
3. Apply the smallest clean fix:
   - Fix Haybale bugs directly in `io.haybale.haybale.*`.
   - Fix bugs in an existing Haybale `features/` patch by updating that patch instead of stacking another one.
4. Add a test covering the fix.
5. Rebuild patches (`--max-workers=1`) and re-run tests.
6. Record the fix under `## [Unreleased] -> ### Fixed` in [CHANGELOG.md](../CHANGELOG.md).

---

## 5. Syncing Upstream Canvas

Keep `upstream` set to `https://github.com/CraftCanvasMC/Canvas.git` and `origin` set to `https://github.com/HaybaleMC/Haybale.git`.

1. Fetch upstream:
   ```powershell
   git fetch upstream
   ```
2. Check new commits: `git log HEAD..upstream/main --oneline`.
3. Merge `upstream/main` on a branch (`chore/upstream-<ref>`).
4. Re-apply patches and fix any conflicts in Haybale's `features/` patches:
   ```powershell
   .\gradlew.bat applyAllPatches --max-workers=1
   ```
5. Rebuild Haybale patches (`--max-workers=1`) and check `git diff` so upstream `base/`, `files/`, and `sources/` patches stay untouched.
6. Run `:canvas-api:test`, `HaybaleTestSuite`, `createPaperclipJar`, `scripts/run-integration-tests.ps1`, and (for bigger updates) `scripts/run-benchmarks.ps1`.
7. Add the upstream commit bump under `## [Unreleased] -> ### Changed` in [CHANGELOG.md](../CHANGELOG.md).

---

## 6. Versioning & Releases

Server JARs are published on **GitHub Releases**, never committed to Git.

### Tags & Filenames

```text
v<mcVersion>-<build>
```

Examples:
- `v26.3-1` -> `haybale-26.3-1.jar`
- `v26.3-5` -> `haybale-26.3-5.jar`
- Local build without `BUILD_NUMBER`: `haybale-26.3-dev.jar`

### Local Build

```powershell
$env:BUILD_NUMBER = "5"
.\gradlew.bat createPaperclipJar --no-configuration-cache
```

Output: `canvas-server/build/libs/haybale-<mcVersion>-<build|dev>.jar`

GitHub Actions (`.github/workflows/haybale-ci-release.yml`) runs tests, builds the Paperclip JAR with `BUILD_NUMBER` from the tag, generates `.sha256`, and uploads both to GitHub Releases.

### Cutting a Release

1. Move `## [Unreleased]` items in [CHANGELOG.md](../CHANGELOG.md) into `## [<mcVersion>-<build>] - YYYY-MM-DD`.
2. Commit the changes.
3. Tag it: `git tag -a v<mcVersion>-<build> -m "Haybale v<mcVersion>-<build>"`.
4. Push `main` and the tag: `git push origin main v<mcVersion>-<build>`.

---

## 7. Keeping the Repo Clean

### Never Commit

- **AI/assistant clutter:** `.agent/`, `.gemini/`, `.claude/`, `.cursor/`, `.windsurf/`, `.codex/`, `.aider*`, `CLAUDE.md`, `AGENTS.md`, scratch notes, or AI co-author trailers.
- **Build & runtime files:** `build/`, `.gradle/`, `run/`, `release/`, `dist/`, `.jar` files (other than `gradle/wrapper/gradle-wrapper.jar`), `.class` files, worlds, plugin folders.
- **Logs & IDE files:** `*.log`, `*.tmp`, `*.hprof`, `hs_err_pid*.log`, `.env`, `.idea/`, `.vscode/`, `*.iml`, `.DS_Store`, `Thumbs.db`.

### Before Committing

1. Check `git status` so only intended files are staged.
2. Check `git diff --cached` for stray debug code or unwanted edits.
3. Confirm upstream Canvas `base/`, `files/`, and `sources/` patches are untouched.
4. Rebuild modified Haybale patches (`--max-workers=1`).
5. Run `:canvas-api:test`, `HaybaleTestSuite`, and live integration tests when runtime code changed.
6. Update [CHANGELOG.md](../CHANGELOG.md) for server changes, and keep connected docs (`README.md`, `docs/`, and [HaybaleMC/docs](https://github.com/HaybaleMC/docs)) in sync.
