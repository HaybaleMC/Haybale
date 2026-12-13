## Summary

<!-- Briefly describe what this PR changes, why it is needed, and link any related issue(s). -->

Closes #

## Change Type

- [ ] New feature / safe compatibility bridge (`feat`)
- [ ] Bug fix (`fix`)
- [ ] Performance improvement (`perf`)
- [ ] Upstream Canvas sync (`chore/upstream`)
- [ ] Documentation or tests (`docs` / `test`)

## Safety & Patch Hygiene Checklist

- [ ] No `TickThread` or `RegionizedServer` ownership checks were disabled or weakened.
- [ ] No unsafe cross-region entity, chunk, or block access was silently allowed.
- [ ] Upstream Canvas `base/`, `files/`, and `sources/` patches remain untouched.
- [ ] Any modified/added Haybale Weaver `features/` patches were rebuilt cleanly (`--max-workers=1`).
- [ ] `CHANGELOG.md` updated under `## [Unreleased]` (for user-visible changes).

## Verification

- [ ] `./gradlew :canvas-api:test`
- [ ] `./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"`
- [ ] Live multi-region integration suite (`scripts/run-integration-tests.ps1` or `scripts/run-integration-tests.sh`) — required for runtime, scheduler, or plugin-loading changes
- [ ] Live plugin / gameplay notes (if applicable):
