# Haybale Plugin Compatibility & Integration Testing Matrix (HB-07)

> **Policy:** No plugin is marked `VERIFIED_COMPATIBLE` merely because it loads. Every third-party plugin must be exercised at runtime under region ticking with zero unhandled thread-ownership violations.

## 1. Automated Live Integration Harness

Haybale ships two auto-discovered Gradle test plugin subprojects and a headless Paperclip runner:

- `haybale-compat-test-plugin/` (`HaybaleCompatTest`, `folia-supported: true`)
- `haybale-legacy-test-plugin/` (`HaybaleLegacyTest`, `folia-supported: false`, depends on `HaybaleCompatTest`)
- `scripts/run-integration-tests.ps1` — boots `haybale-26.3-dev.jar` in an isolated temporary directory with `-Dhaybale.integrationTest=true` and verifies:
  1. `T01_PLUGIN_LOADING_AND_METADATA`: Marked vs. experimentally approved unmarked loading, `CraftMagicNumbers#checkSupported` Spigot policy enforcement, and `PluginMeta#isFoliaSupported()` honesty.
  2. `T02_DEPENDENCY_ORDERING`: Topological enable ordering across marked and experimental plugins.
  3. `T03_T04_MULTI_REGION_SCHEDULER`: Two distinct active Overworld regions (`(0, 0)` and `(200, 200)`) ticking independently via `RegionScheduler`.
  4. `T05_CROSS_REGION_PROTECTION`: Cross-region block mutation and off-global force-loaded chunk read (`isChunkForceLoaded`) throw `IllegalStateException` and record `THREAD_VIOLATION` attributed to the plugin.
  5. `T06_ENTITY_SCHEDULER_AND_REGION_TRANSFER`: `EntityScheduler` tracks entity across `teleportAsync` (Region A -> Region B) and bridged legacy `Entity#teleport` (Region B -> Region A) and fires its `retired` callback on removal.
  6. `T07_LEGACY_ASYNC_BRIDGE_AND_CANCEL`: Legacy `BukkitScheduler` async tasks bridge safely to `FoliaAsyncScheduler` with `cancelTask` support.
  7. `T08_LEGACY_SYNC_CALLER_REGION_POLICY`: Off-region sync scheduling is rejected (`SCHEDULER_UNSUPPORTED`); on-region sync scheduling executes on the owning region under `CALLER_REGION_OR_REJECT`.
  8. `T09_EVENT_EXECUTION_AND_EXCEPTION_HANDLING`: Event dispatch and exception capture record telemetry in `HaybaleCompatibilityRegistry` without crashing the region.
  9. `T10_PAPER_API_AND_HAYBALE_COMMANDS`: Off-region `Bukkit#getTPS()`, `getAverageTickTime()`, and `getTickTimes()`, world metadata on global tick, Folia-scheduled timed `PermissionAttachment`, off-global `World#setPVP` global-world-settings bridge + bridge hit telemetry, and `/haybale version`, `/haybale compatibility`, `/haybale compatibility plugins`, `/haybale compatibility inspect <plugin>`, `/haybale diagnostics`, `/haybale diagnostics report`, `/haybale compatibility reload`.
  10. `T10B_UNSUPPORTED_API_ATTRIBUTION_AND_CLEAR`: Real plugin-attributed `UNSUPPORTED_API` telemetry across `CraftServer#unloadWorld`, `CraftServer#reload`, `CraftServer#reloadData`, `CraftServerTickManager` (`Bukkit#getServerTickManager()`), and `CraftWorld#getTickableTileEntityCount`, followed by `/haybale compatibility clear` resetting failure counters while preserving plugin evaluations (plus startup compatibility summary log verification in `stdout.log`).
  11. `T10C_GLOBAL_TICK_TIME_AND_WEATHER_BRIDGE`: Off-global region-thread calls to `World#setTime`, `World#setStorm`, and `World#setWeatherDuration` dispatch safely onto the global tick thread while invalid arguments (`setFullTime(-1L)`) still fail synchronously.
  12. `T11_PLUGIN_DISABLE_AND_SHUTDOWN`: Clean `onDisable()` for both plugins and server exit code `0`.

Run locally:

```powershell
.\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1
```

---

## 2. Tested Third-Party Plugins (Minecraft `26.3`)

| Plugin & Version | Upstream Support Model | Haybale Build Tested | Haybale Status | Config Requirements & Verified Notes |
| :--- | :--- | :--- | :--- | :--- |
| **spark** (bundled) | Canvas built-in Folia region profiler (`FoliaSparkPlugin`) | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE (Bundled)** | Starts cleanly on MC 26.3 (`spark tps` verified live). Standalone `BukkitSparkPlugin` JAR is skipped by design when bundled spark is active. |
| **LuckPerms `5.5.95`** | Native Folia support (`folia-supported: true`) | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly (`Running on Bukkit - Haybale`, H2 storage), handled live player joins and permissions with `0` failures. |
| **SkinsRestorer `15.12.7`** | Native Folia support (`folia-supported: true`) | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly in standalone mode using Paper join listener with `0` failures across live player logins. |
| **TAB `6.2.1`** | Native Folia support (`folia-supported: true`) | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly (`paper_26_2` NMS, `72ms`) with `0` failures during live player sessions. |
| **LetMeDespawn `1.26.10.3`** | Native Folia support (`Folia scheduling`) | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly with native Folia scheduling and `0` failures. |
| **SkBee `3.26.0`** | Native Paper/Folia plugin (`folia-supported: true`) | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE (Partial Features)** | Loaded 532 Skript elements and `NBTAPI MC26_3` (Folia detected cleanly) with `0` failures. Scoreboard and World Creator elements intentionally self-disable on Folia. Requires `Skript` enabled first. |
| **Skript `2.17.2`** | Unmarked Paper/Spigot (`folia-supported: false`) | `alpha.2`–`26.3-3` | **EXPERIMENTAL_WORKING** | Works zero-config under default `ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL` (under stricter `CALLER_REGION_OR_EXPLICIT_GLOBAL`, add `Skript` to `global-sync-approved-plugins`). Loaded 3 live scripts (18 structures) and ran `/perfbar on` & `/bigspawn` (5,643 entities @ 20.00 TPS / 28.61 MSPT) with `0` failures. Cross-region/async world mutations remain guarded by `TickThread`. |
| **tps-hud `2.0.0+26.2`** | Unmarked Paper/Spigot (`folia-supported: false`) | `26.3-3` | **EXPERIMENTAL_PARTIAL (Plugin Bug)** | `CraftServer#getTickTimes()` crash is fixed; plugin loads and ticks without Haybale failures, but has an upstream plugin bug sending on unregistered plugin channel `tpshud:tps`. |
| **Chunky `1.5.120`** | Native Folia support (`folia-supported: true`) | `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly and verified live under Canvas/Moonrise chunk system with `0` failures. |
| **FancyNpcs `2.12.1+383`** | Native Paper/Folia support | `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly alongside FancyHolograms with `0` failures. |
| **CoreProtect `25.0`** *(DuckDB)* | Native Paper/Folia build | `26.3-3` | **VERIFIED_COMPATIBLE** | Initialized DuckDB storage and enabled cleanly with `0` failures. |
| **DiscordSRV `1.30.5`** | Unmarked Paper/Spigot (`folia-supported: false`) | `26.3-3` | **EXPERIMENTAL_WORKING** | Enabled cleanly under default `ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL` with `0` failures. |
| **VoidGen** | World generator plugin | `26.3-4` | **VERIFIED_COMPATIBLE (Generator)** | Initialized default void generator cleanly with `0` Haybale failures (note: pair with a Folia-native world manager such as [Worlds](https://modrinth.com/plugin/worlds), not Multiverse-Core). |
| **peyajAuth `1.8.2`** *(+ bundled PacketEvents `2.15.0`)* | Native Folia/Paper plugin (`folia-supported: true`) | `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly (`AsyncPlayerSpawnLocationEvent`, SQLite + HikariCP, PlaceholderAPI expansion, automated SQLite backup rotation), handled live premium auto-login with `0` failures (earlier `1.8.1` off-region `/login` callback issue resolved). |
| **PlaceholderAPI `2.12.3`** | Native Folia support | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly; registered `skinsrestorer`, `peyajauth`, `voicechat`, and external `server` expansions with `0` errors. |
| **PacketEvents `2.15.0`** *(standalone)* | Native Folia support | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Loaded & enabled cleanly standalone alongside `peyajAuth`, loaded `V_26_3`/`V_26_4` mappings on live joins with `0` errors. |
| **ViaVersion `5.13.0`** | Native Folia support | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Detected MC `26.3 (777)` and loaded mappings cleanly (`0` errors). |
| **ViaBackwards `5.13.0`** | Native Folia support | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly alongside ViaVersion (`0` errors). |
| **Geyser-Spigot `2.12.2-b1333`** | Native Folia support | `alpha.5`, `26.3-3` | **ENABLED_CLEAN (Bedrock Client Test Pending)** | Loaded custom blocks/items, started NetherNet signaling on `udp/19132` (`1.877s`, `0` errors). |
| **Simple Voice Chat `2.6.27`** | Native Folia support | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE (Handshake Verified)** | Initialized compatibility v20 for `26.3.build.3-stable`, hooked PlaceholderAPI + ViaVersion, started voice server on `0.0.0.0:24454`, completed live secret handshakes with `0` errors. |
| **FancyHolograms `3.0.0-SNAPSHOT.95`** | Native Paper/Folia dev build | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly (`0` startup failures) and verified live in-game (`/hologram create`, `move_here`, `text_shadow`, `add_line`, `remove_line`, persisted across restart) with `0` gameplay/thread errors. |
| **Essentials `2.22.0`** *(standard build)* | Unmarked Paper/Spigot (`folia-supported: false`) | `alpha.5`, `26.3-2`, `26.3-3` | **EXPERIMENTAL_WORKING** | Works zero-config on `26.3-3` (`Loaded 46312 items`, 20+ Paper providers bound). Verified live with **`0` runtime failures** (`thread=0, scheduler=0, api=0, events=0`): `/gmc`, `/gms` (+ death/respawn), `/time day`, `/time night`, `/warp`, `/back`, `/fly`, `/flyspeed`, `/vanish`, `/invsee`, `/kit`, `/enderchest`, `/heal`, `/feed`, `/tps`. Remaining to test: cross-dimension/far-region `/warp`/`/sethome`/`/home`/`/tpa`, `/weather`, and Vault economy (`/bal`, `/pay`). |
| **FastAsyncWorldEdit `2.16.3+44adc13`** *(Paper NMS build)* | Paper NMS adapter (`v26_3`) | `alpha.2` | **KNOWN_INCOMPATIBLE (Paper Build)** | Enables under `EXPLICIT_GLOBAL_ONLY`, but fails at runtime (`//wand`) with `NoSuchFieldError: MinecraftServer.currentTick` due to Paper-only NMS access. Requires a Folia-compatible WorldEdit/FAWE build. |
| **Multiverse-Core `5.8.2`–`5.8.3`** | Single-threaded Paper/Spigot | `alpha.2`, `26.3-4` | **KNOWN_INCOMPATIBLE** | Crashes during `onEnable()` and console `/mv create` on `LoadedMultiverseWorld#readSpawnFromWorld` → `BlockSafety` cross-region `CraftBlock#getType()` (`TickThread` violation), fails player `/mv create` on off-global `CraftServer#createWorld()`, and relies on unsupported synchronous `Server#unloadWorld`. Recommend adding to `blocked-plugins` and using a Folia-native world manager such as **[Worlds](https://modrinth.com/plugin/worlds)** (by TheNextLvl). |

---

## 3. Prioritized Testing Backlog (Next Plugins to Test)

### Tier 1 — Core Server Essentials (Remaining)
| Plugin | Why Test It | What to Verify in Live Testing |
| :--- | :--- | :--- |
| **Vault / VaultUnlocked** | Economy, permissions, and chat hook standard | Service registration with LuckPerms + an economy plugin; async/multi-region balance & permission lookups. |
| **EssentialsX** *(add `Essentials` to `global-sync-approved-plugins` + test Folia branch)* | Most widely used core commands/homes/warps/economy plugin | `/home`, `/warp`, `/tpa`, `/spawn` (`teleportAsync` vs `teleport`), `/pay`, `/bal`, kit giving, join/quit listeners, legacy scheduler calls. |
| **ProtocolLib** | Version-sensitive NMS packet hooks | MC 26.3 build compatibility, packet listener thread safety under region ticking. |

### Tier 2 — Protocol & Cross-Play (Remaining)
| Plugin | Why Test It | What to Verify in Live Testing |
| :--- | :--- | :--- |
| **Floodgate** | Bedrock authentication paired with Geyser | Paired handshake with Geyser + LuckPerms UUID handling + live Bedrock client login. |
| **ViaRewind** | Legacy Java client compatibility | Protocol translation during region transfers and chunk loading. |

### Tier 3 — World Protection, Building & Logging
| Plugin | Why Test It | What to Verify in Live Testing |
| :--- | :--- | :--- |
| **WorldEdit** *(Folia fork / latest build)* | Core building tool (alternative to Paper FAWE) | `//wand`, `//pos1`, `//pos2`, `//set`, `//undo` within one region and strictly checking cross-region `TickThread` safety. |
| **WorldGuard** | Region flags & protection standard | Flag checks on block break/place, PvP, mob spawn, entry/exit across region boundaries; check for `BukkitScheduler` / cross-region violations. |
| **Worlds** *(by TheNextLvl)* + **PerWorlds** | Native Folia multi-world replacement for Multiverse-Core | Runtime `/world create` (void/flat/nether), per-world spawn/teleport safety, and per-world inventory isolation. |
| **GriefPrevention** *(or Folia fork)* | Survival land claiming | Claim creation with golden shovel, piston/explosion/trust checks across chunks and regions. |

### Tier 4 — Gameplay, Economy, Chat & Admin Utilities
| Plugin | Why Test It | What to Verify in Live Testing |
| :--- | :--- | :--- |
| **GrimAC** | Modern Folia-aware anti-cheat | Movement/combat checks across region transfers and teleports, PacketEvents integration, MSPT overhead. |
| **BlueMap** *(or Squaremap)* | Live web map renderer | Async chunk rendering, marker updates, zero off-region chunk-read violations. |
| **QuickShop-Hikari** *(or ChestShop)* | Player chest shops | Shop creation/purchase, display entities across region ticks, Vault economy integration. |
| **DecentHolograms** | Packet-based holograms (alternative to FancyHolograms) | Spawning/updating holograms across regions without off-region entity violations. |
| **Citizens** | NPCs | NPC spawning, ticking, AI pathfinding, and chunk unload/reload under Folia region ownership. |
