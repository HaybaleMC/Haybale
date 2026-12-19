<div align="center">
  <img src="./assets/Haybale.svg" alt="Haybale" width="190" />
  <h1>Haybale</h1>
  <p>A region-threaded Minecraft server fork of <a href="https://github.com/CraftCanvasMC/Canvas">Canvas</a> that brings practical Paper/Bukkit plugin compatibility without weakening thread safety.</p>
  <p>
    <a href="https://haybalemc.github.io/">Website</a> ·
    <a href="https://haybalemc.github.io/downloads/">Downloads</a> ·
    <a href="https://haybalemc.github.io/docs/">Documentation</a> ·
    <a href="https://haybalemc.github.io/docs/compatibility/plugins">Tested Plugins</a> ·
    <a href="https://discord.gg/hZAaKgrHAW">Discord</a>
  </p>
  <p>
    <a href="https://github.com/HaybaleMC/Haybale/releases"><img src="https://img.shields.io/github/v/release/HaybaleMC/Haybale?include_prereleases&label=release&color=ca8a04" alt="Release" /></a>
    <a href="https://github.com/HaybaleMC/Haybale/actions"><img src="https://img.shields.io/github/actions/workflow/status/HaybaleMC/Haybale/haybale-ci-release.yml?branch=main&label=CI" alt="CI Status" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL-3.0" /></a>
  </p>
</div>

---

## Overview

Canvas splits worlds into separate regions that tick in parallel. Haybale bridges common legacy Paper/Bukkit APIs onto region-safe schedulers while keeping every thread guard intact:

- **Safe Bridges** — Toggleable compatibility bridges for legacy schedulers, sync teleports, global world setters, console command dispatch, metadata, permissions, and TPS queries.
- **Zero Weakened Checks** — `TickThread` and `RegionizedServer` guards stay 100% enforced, and `PluginMeta#isFoliaSupported()` is never faked.
- **Per-Plugin Diagnostics** — Tracks thread violations, unsupported APIs, and bridge hits per plugin via `/haybale`.
- **Clean Fork Layout** — All Haybale code lives in `io.haybale.haybale.*` and `features/` patches; upstream Canvas base, file, and source patches stay untouched.

> **Experimental:** Back up worlds before migrating an existing Paper server. World safety always takes priority over plugin compatibility.

---

## Get Started

- **[Download Haybale](https://haybalemc.github.io/downloads/)** — Stable (`26.3`) and rolling dev (`26.4.1`) Paperclip JARs (Java 25).
- **[Getting Started Guide](https://haybalemc.github.io/docs/guide/getting-started)** — Manual setup and [Pterodactyl / Pelican egg](docs/pterodactyl/egg-haybale.json).
- **[Configuration & Bridges](https://haybalemc.github.io/docs/guide/configuration)** — Full `config/haybale.yml` reference and [bridge list](https://haybalemc.github.io/docs/guide/bridges).
- **[Commands & Permissions](https://haybalemc.github.io/docs/guide/commands)** — `/haybale` inspection, diagnostics, and report exports.
- **[Tested Plugins & Benchmarks](https://haybalemc.github.io/docs/compatibility/plugins)** — Live plugin test results, [benchmarks](https://haybalemc.github.io/docs/compatibility/benchmarks), and [Changelog](CHANGELOG.md).

---

## Building

Requires **Java 25** and Git (`user.name` / `user.email` configured). See the [Building & Contributing guide](https://haybalemc.github.io/docs/development/building) and [DEVELOPMENT_GUIDELINES.md](docs/DEVELOPMENT_GUIDELINES.md) for full instructions.

```bash
./gradlew applyAllPatches
./gradlew createPaperclipJar
./gradlew :canvas-api:test :canvas-server:test --tests "io.haybale.haybale.HaybaleTestSuite"
```

---

## bStats

[![bStats](https://bstats.org/signatures/server-implementation/Haybale.svg)](https://bstats.org/plugin/server-implementation/Haybale/36031)

---

## License

Licensed under **[GPL-3.0](LICENSE)** with all upstream notices preserved (`canvas-server/src/main/resources/META-INF/licenses/`).
