# Haybale Development, Patch, and Release Guidelines

This document defines the standard workflow for updating, adding features, fixing bugs, packaging server JAR releases, and keeping the Haybale GitHub repository clean.

---

## 1. Repository Structure & Patch Ownership

Haybale is a fork of [Canvas](https://github.com/CraftCanvasMC/Canvas) built with Gradle and Weaver. Keep Haybale changes strictly separated from upstream patches so upstream updates stay predictable:

- **Haybale source code:** `canvas-server/src/main/java/io/haybale/haybale/...`
- **Haybale unit tests:** `canvas-server/src/test/java/io/haybale/haybale/...` (all test classes tagged `@Tag("Haybale")` and registered in `HaybaleTestSuite`)
- **Haybale integration & benchmark plugins:** `haybale-compat-test-plugin/`, `haybale-legacy-test-plugin/`, `haybale-benchmark-plugin/`
- **Haybale Weaver patches:** Only in `features/` directories (plus `canvas-server/build.gradle.kts.patch` when build/manifest changes are required):
  - `canvas-api/paper-patches/features/`
  - `canvas-server/paper-patches/features/`
  - `canvas-server/minecraft-patches/features/`
- **Never modify upstream Canvas `base/`, `files/`, or `sources/` patches.**

### Non-Negotiable Architecture Rules

1. Preserve Canvas's region-threading architecture and pluggable schedulers.
2. Never disable or weaken `TickThread` ownership checks.
3. Never silently allow unsafe cross-region entity, chunk, or block access.
4. Keep `PluginMeta#isFoliaSupported()` strictly honest, enforce `blocked-plugins`, and fall back to `strictFallback()` if `config/haybale.yml` is malformed.
5. Never mark third-party plugins as compatible unless actually tested under multi-region load.

---

## 2. Branching & Commit Conventions

Use short-lived topic branches off `main` for every change:

| Change Type | Branch Prefix | Commit Prefix | Example |
| :--- | :--- | :--- | :--- |
| New feature | `feat/<slug>` | `feat(<scope>): ...` | `feat(scheduler): add safe async bridge` |
| Bug fix | `fix/<slug>` | `fix(<scope>): ...` | `fix(compat): prevent NPE on missing provides` |
| Upstream sync | `chore/upstream-<version>` | `chore(upstream): sync Canvas <short-sha>` | `chore(upstream): sync Canvas 7b8da22c` |
| Performance | `perf/<slug>` | `perf(<scope>): ...` | `perf(diagnostics): avoid extra stack frame allocation` |
| Docs / Tests | `docs/<slug>`, `test/<slug>` | `docs:` / `test:` | `docs: update compatibility matrix` |

- Keep commits atomic, descriptive, and scoped to one logical change.
- Do **not** include AI tool metadata, prompt logs, or AI co-author trailers in commit messages.

---

## 3. Workflow: Adding a Feature

1. Create a branch: `git checkout -b feat/<short-name>`.
2. Place new logic in `io.haybale.haybale.*` whenever possible to minimize hooks inside upstream Paper/Minecraft files.
3. If an upstream file must be patched, keep the hook minimal and isolate it in a dedicated `features/` patch (`HB-XX-...` or descriptive feature patch name).
4. Rebuild patches (always pass `--max-workers=1` on Windows to avoid Git index lock races):
   ```powershell
   .\gradlew.bat rebuildPaperApiFeaturePatches :canvas-server:rebuildAllServerFeaturePatches rebuildPaperSingleFilePatches --max-workers=1
   ```
5. Add unit tests under `canvas-server/src/test/java/io/haybale/haybale/` (`@Tag("Haybale")`) and register them in `HaybaleTestSuite`.
6. Run verification:
   ```powershell
   .\gradlew.bat :canvas-api:test
   .\gradlew.bat :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"
   ```
7. For runtime/threading/loading changes, also build Paperclip and run the live integration suite:
   ```powershell
   .\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
   powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1
   ```
8. Document Haybale server software changes (features, compatibility bridges, commands, config, runtime fixes — not repo/CI/docs housekeeping) under `## [Unreleased] -> ### Added` in [CHANGELOG.md](../CHANGELOG.md).

---

## 4. Workflow: Fixing a Bug

1. Create a branch: `git checkout -b fix/<short-name>`.
2. Reproduce the bug and identify the exact root cause before editing.
3. Apply the smallest reliable fix:
   - If the bug is in Haybale code (`io.haybale.haybale.*`), fix it directly there.
   - If the bug is in an existing Haybale `features/` patch, amend that patch cleanly rather than stacking redundant patches.
   - If fixing an upstream/compatibility edge case in Paper/Minecraft code, add a focused, clearly named `features/` patch.
4. Add a regression test that fails without the fix and passes with it.
5. Rebuild patches (`--max-workers=1`) and re-run unit tests (and live integration tests if runtime behavior changed).
6. Record the fix under `## [Unreleased] -> ### Fixed` in [CHANGELOG.md](../CHANGELOG.md).

---

## 5. Workflow: Updating Upstream Canvas / Minecraft

Keep `upstream` pointing to `https://github.com/CraftCanvasMC/Canvas.git` and `origin` pointing to `https://github.com/HaybaleMC/Haybale.git`.

1. Fetch upstream:
   ```powershell
   git fetch upstream
   ```
2. Inspect incoming commits and Minecraft/Paper ref changes (`git log HEAD..upstream/main --oneline`).
3. Create an update branch (`git checkout -b chore/upstream-<mcVersion-or-sha>`) and merge or rebase `upstream/main` without discarding Haybale commits or license notices.
4. Re-apply patches and resolve conflicts cleanly in Haybale's `features/` patches:
   ```powershell
   .\gradlew.bat applyAllPatches
   ```
5. Rebuild Haybale patches cleanly (`--max-workers=1`) and verify `git diff` shows zero unintended edits to upstream Canvas base/file/source patches.
6. Run the full verification suite:
   - `.\gradlew.bat :canvas-api:test`
   - `.\gradlew.bat :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"`
   - `.\gradlew.bat createPaperclipJar`
   - `scripts/run-integration-tests.ps1`
   - `scripts/run-benchmarks.ps1` (confirm no tick-loop or GC regression)
7. Record the upstream commit/MC version bump under `## [Unreleased] -> ### Changed` in [CHANGELOG.md](../CHANGELOG.md).

---

## 6. Server JAR Versioning & Release Packaging

Server JARs are distributed via **GitHub Releases** — never committed to Git.

### Version & Tag Scheme (Paper Style)

Use Paper-style sequential build tags anchored to the target Minecraft version:

```text
v<mcVersion>-<build>
```

Examples:
- First build for MC 26.3: `v26.3-1` → `haybale-26.3-1.jar`
- Second build for MC 26.3: `v26.3-2` → `haybale-26.3-2.jar`
- Local development build (no `BUILD_NUMBER` env var): `haybale-26.3-dev.jar`

### Release Artifact Naming

Build the runnable server JAR from a clean working tree:

```powershell
$env:BUILD_NUMBER = "1"
.\gradlew.bat createPaperclipJar --no-configuration-cache
```

Output path: `canvas-server/build/libs/haybale-<mcVersion>-<build|dev>.jar`

GitHub Actions (`.github/workflows/haybale-ci-release.yml`) automatically runs tests, builds the server JAR with `BUILD_NUMBER` parsed from the `v<mcVersion>-<build>` tag, generates the SHA-256 checksum, and publishes both assets to GitHub Releases:

- `haybale-<mcVersion>-<build>.jar`
- `haybale-<mcVersion>-<build>.jar.sha256`

Generate a checksum locally in PowerShell if needed:

```powershell
(Get-FileHash .\haybale-26.3-1.jar -Algorithm SHA256).Hash.ToLower()
```

### Release Steps

1. Move entries from `## [Unreleased]` in [CHANGELOG.md](../CHANGELOG.md) into a dated build heading (e.g., `## [26.3-1] - YYYY-MM-DD`).
2. Commit the changelog update (`chore(release): prepare v<mcVersion>-<build>`).
3. Create an annotated Git tag: `git tag -a v<mcVersion>-<build> -m "Haybale v<mcVersion>-<build>"`.
4. Push `main` and the tag (`git push origin main v<mcVersion>-<build>`).
5. GitHub Actions automatically verifies unit tests, builds `haybale-<mcVersion>-<build>.jar` + `.sha256`, and publishes the GitHub Release.

---

## 7. Repository Hygiene (No Clutter, No AI Artifacts)

The GitHub repository must stay strictly clean and production-focused.

### Never Commit or Push

- **AI / assistant files & traces:** `.agent/`, `.gemini/`, `.claude/`, `.cursor/`, `.windsurf/`, `.codex/`, `.aider*`, `CLAUDE.md`, `AGENTS.md`, scratch notes, prompt transcripts, or AI co-author lines.
- **Build & runtime outputs:** `build/`, `.gradle/`, `run/`, `release/`, `dist/`, compiled `.jar` files (except `gradle/wrapper/gradle-wrapper.jar`), `.class` files, server worlds, plugin data folders.
- **Logs, dumps, and local configs:** `*.log`, `*.tmp`, `*.hprof`, `hs_err_pid*.log`, `.env`, `.idea/`, `.vscode/`, `*.iml`, `.DS_Store`, `Thumbs.db`.
- **Unnecessary files:** One-off test scripts, duplicate docs, dead code, or unreviewed changes outside the task scope.

### Mandatory Pre-Commit & Pre-Push Checklist

Before every commit and push, verify:

1. `git status` lists **only** intentional source, patch, test, script, or documentation files.
2. `git diff --cached` contains zero debug prints, temporary hacks, stray whitespace, or AI-related files/comments.
3. No upstream Canvas `base/`, `files/`, or `sources/` patches were accidentally modified.
4. Haybale feature patches were rebuilt cleanly (`--max-workers=1`).
5. Relevant tests (`:canvas-api:test`, `HaybaleTestSuite`, and integration tests when applicable) were executed and passed.
6. [CHANGELOG.md](../CHANGELOG.md) reflects the update, feature, or bug fix.
