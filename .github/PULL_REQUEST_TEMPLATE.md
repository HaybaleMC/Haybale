## Summary

<!-- Briefly explain what this PR changes, why, and link any related issues. -->

Closes #

## Type of Change

- [ ] New feature / compatibility bridge (`feat`)
- [ ] Bug fix (`fix`)
- [ ] Performance (`perf`)
- [ ] Upstream Canvas sync (`chore/upstream`)
- [ ] Docs or tests (`docs` / `test`)

## Checklist

- [ ] `TickThread` and `RegionizedServer` checks are untouched.
- [ ] No unsafe cross-region entity, chunk, or block access was added.
- [ ] Upstream Canvas `base/`, `files/`, and `sources/` patches are untouched.
- [ ] Modified/new Haybale `features/` patches were rebuilt cleanly (`--max-workers=1`).
- [ ] `CHANGELOG.md` updated under `## [Unreleased]` (for server changes).

## Testing

- [ ] `./gradlew :canvas-api:test`
- [ ] `./gradlew :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"`
- [ ] Live integration tests (`scripts/run-integration-tests.ps1` or `scripts/run-integration-tests.sh`)
- [ ] Notes from live server testing (if any):
