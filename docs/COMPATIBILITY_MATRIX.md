# Plugin Compatibility & Live Tests

> A plugin is only marked `VERIFIED_COMPATIBLE` after being tested live under region ticking with zero thread errors. Just loading on startup is not enough.

## 1. Automated Live Tests

Haybale includes two test plugins and headless Paperclip runners:

- `haybale-compat-test-plugin/` (`HaybaleCompatTest`, `folia-supported: true`)
- `haybale-legacy-test-plugin/` (`HaybaleLegacyTest`, `folia-supported: false`, depends on `HaybaleCompatTest`)
- `scripts/run-integration-tests.ps1` / `scripts/run-integration-tests.sh` — starts the Paperclip JAR in a temp folder with `-Dhaybale.integrationTest=true` and checks:
  1. `T01_PLUGIN_LOADING_AND_METADATA`: Marked vs approved unmarked loading, Spigot check rules, and honest `isFoliaSupported()`.
  2. `T02_DEPENDENCY_ORDERING`: Load/enable order across marked and unmarked plugins.
  3. `T03_T04_MULTI_REGION_SCHEDULER`: Two separate Overworld regions (`(0, 0)` and `(200, 200)`) ticking independently.
  4. `T05_CROSS_REGION_PROTECTION`: Cross-region block edits and off-global `isChunkForceLoaded` reads throw `IllegalStateException` and log `THREAD_VIOLATION`.
  5. `T06_ENTITY_SCHEDULER_AND_REGION_TRANSFER`: `EntityScheduler` follows an entity across `teleportAsync` (A -> B) and bridged `Entity#teleport` (B -> A), then runs its retired callback on removal.
  6. `T07_LEGACY_ASYNC_BRIDGE_AND_CANCEL`: Legacy `BukkitScheduler` async tasks run on `FoliaAsyncScheduler` and cancel cleanly.
  7. `T08_LEGACY_SYNC_CALLER_REGION_POLICY`: Off-region sync tasks fail under `CALLER_REGION_OR_REJECT`; on-region sync tasks run on the caller's region.
  8. `T09_EVENT_EXECUTION_AND_EXCEPTION_HANDLING`: Event exceptions are tracked under the plugin without crashing the region.
  9. `T10_PAPER_API_AND_HAYBALE_COMMANDS`: Off-region `getTPS()`, `getAverageTickTime()`, and `getTickTimes()`, world metadata, timed `PermissionAttachment`, off-global `setPVP`/`setGameRule`/`setChunkForceLoaded` bridges, off-region `dispatchCommand(Entity, ...)`, read-only `ServerTickManager` getters, bridge hit counters, and `/haybale` subcommands.
  10. `T10B_UNSUPPORTED_API_ATTRIBUTION_AND_CLEAR`: Tracks `UNSUPPORTED_API` on `unloadWorld`, `reload`, `reloadData`, `CraftServerTickManager` mutators, and `getTickableTileEntityCount`, then checks `/haybale compatibility clear` and the startup summary log.
  11. `T10C_GLOBAL_TICK_TIME_AND_WEATHER_BRIDGE`: Off-global `setTime`, `setStorm`, and `setWeatherDuration` run on the global tick thread while invalid args (`setFullTime(-1L)`) still fail right away.
  12. `T11_PLUGIN_DISABLE_AND_SHUTDOWN`: Clean plugin disable and exit code `0`.

Run locally:

```powershell
.\gradlew.bat createPaperclipJar :haybale-compat-test-plugin:jar :haybale-legacy-test-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-integration-tests.ps1
```

---

## 2. Tested Plugins (Minecraft `26.3`)

| Plugin & Version | Upstream Support | Build Tested | Status | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **spark** (bundled) | Canvas built-in Folia profiler | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE (Bundled)** | Works out of the box (`spark tps` tested live). Standalone `BukkitSparkPlugin` is skipped when bundled spark is active. |
| **LuckPerms `5.5.95`** | Native Folia (`folia-supported: true`) | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE** | Clean startup (`Running on Bukkit - Haybale`, H2), tested joins and permissions with `0` errors. |
| **SkinsRestorer `15.12.7`** | Native Folia (`folia-supported: true`) | `alpha.1`–`26.3-3` | **VERIFIED_COMPATIBLE** | Clean standalone startup with Paper join listener, `0` errors on player joins. |
| **TAB `6.2.1`** | Native Folia (`folia-supported: true`) | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE** | Clean startup (`paper_26_2` NMS, `72ms`), `0` errors in live play. |
| **LetMeDespawn `1.26.10.3`** | Native Folia | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE** | Uses Folia scheduling cleanly, `0` errors. |
| **SkBee `3.26.0`** | Native Paper/Folia (`folia-supported: true`) | `alpha.3`–`26.3-3` | **VERIFIED_COMPATIBLE (Partial)** | Loaded 532 elements and `NBTAPI MC26_3` with `0` errors. Scoreboard and World Creator elements self-disable on Folia. Needs `Skript`. |
| **Skript `2.17.2`** | Unmarked Paper/Spigot (`folia-supported: false`) | `alpha.2`–`26.3-3` | **EXPERIMENTAL_WORKING** | Works with default config (`ALLOW_UNMARKED` + `CALLER_REGION_OR_GLOBAL`). Tested 3 scripts including `/perfbar on` and `/bigspawn` (5,643 entities @ 20.00 TPS / 28.61 MSPT) with `0` errors. Cross-region edits stay blocked by `TickThread`. |
| **tps-hud `2.0.0+26.2`** | Unmarked Paper/Spigot (`folia-supported: false`) | `26.3-3` | **EXPERIMENTAL_PARTIAL (Plugin Bug)** | `getTickTimes()` crash is fixed and Haybale logs `0` errors, but the plugin itself tries to send on unregistered channel `tpshud:tps`. |
| **Chunky `1.5.120`** | Native Folia (`folia-supported: true`) | `26.3-3` | **VERIFIED_COMPATIBLE** | Clean startup and live run under Canvas/Moonrise with `0` errors. |
| **FancyNpcs `2.12.1+383`** | Native Paper/Folia | `26.3-3` | **VERIFIED_COMPATIBLE** | Clean startup alongside FancyHolograms with `0` errors. |
| **CoreProtect `25.0`** *(DuckDB)* | Native Paper/Folia | `26.3-3` | **VERIFIED_COMPATIBLE** | DuckDB initialized and enabled cleanly with `0` errors. |
| **DiscordSRV `1.30.5`** | Unmarked Paper/Spigot (`folia-supported: false`) | `26.3-3` | **EXPERIMENTAL_WORKING** | Enabled cleanly under default config with `0` errors. |
| **VoidGen** | World generator | `26.3-4` | **VERIFIED_COMPATIBLE (Generator)** | Default void generator initialized with `0` Haybale errors. Pair with a Folia world manager like [Worlds](https://modrinth.com/plugin/worlds-1), not Multiverse-Core. |
| **peyajAuth `1.8.2`** *(+ PacketEvents `2.15.0`)* | Native Folia/Paper (`folia-supported: true`) | `26.3-3` | **VERIFIED_COMPATIBLE** | SQLite + HikariCP, PlaceholderAPI expansion, and live logins all ran with `0` errors. |
| **PlaceholderAPI `2.12.3`** | Native Folia | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Enabled cleanly with `skinsrestorer`, `peyajauth`, `voicechat`, and `server` expansions (`0` errors). |
| **PacketEvents `2.15.0`** *(standalone)* | Native Folia | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Loaded `V_26_3`/`V_26_4` mappings on live joins with `0` errors. |
| **ViaVersion `5.13.0`–`5.13.2`** | Native Folia | `alpha.5`, `26.3-6` | **VERIFIED_COMPATIBLE** | Detected MC `26.3 (777)` cleanly (`0` errors). |
| **ViaBackwards `5.13.0`–`5.13.2`** | Native Folia | `alpha.5`, `26.3-6` | **VERIFIED_COMPATIBLE** | Clean startup with ViaVersion (`0` errors). |
| **Geyser-Spigot `2.12.2-b1342`** | Native Folia | `alpha.5`, `26.3-6` | **ENABLED_CLEAN (Bedrock Test Pending)** | Started NetherNet on `udp/19132` with Floodgate (`0` errors). |
| **Floodgate `2.2.5-SNAPSHOT` *(b143)*** | Native Folia | `26.3-6` | **ENABLED_CLEAN (Bedrock Test Pending)** | Booted cleanly with Geyser and registered SkinsRestorer listener (`0` errors). |
| **AdvancedServerList `6.0.0-b3`** | Native Paper/Folia | `26.3-6` | **VERIFIED_COMPATIBLE** | Enabled cleanly and detected Haybale (`peyaj:haybale`, `0` errors). |
| **PlugManX `3.2.1`** | Native Paper/Folia | `26.3-6` | **VERIFIED_COMPATIBLE** | Recognized Haybale and hot-reloaded plugins live (`0` Haybale errors). |
| **Multiverse-Inventories `5.3.7`** | Unmarked Paper/Spigot (`folia-supported: false`) | `26.3-6` | **EXPERIMENTAL_WORKING** | Enabled cleanly under `ALLOW_UNMARKED` (`0` errors). |
| **Simple Voice Chat `2.6.27`** | Native Folia | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Hooked PlaceholderAPI + ViaVersion, started on `0.0.0.0:24454`, completed live handshakes with `0` errors. |
| **FancyHolograms `3.0.0-SNAPSHOT.95`** | Native Paper/Folia dev build | `alpha.5`, `26.3-3` | **VERIFIED_COMPATIBLE** | Tested `/hologram create`, `move_here`, `text_shadow`, `add_line`, `remove_line`, and restart persistence with `0` errors. |
| **[Worlds](https://modrinth.com/plugin/worlds-1)** | Native Folia/Paper | `26.3-9` | **VERIFIED_COMPATIBLE** | Multi-world management verified on live `26.3` UHC server (`0` errors). Recommended Multiverse-Core replacement. |
| **WorldGuard** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Region protection verified on live `26.3` server (`0` errors). |
| **FastAsyncWorldEdit** *(Folia build)* | Native Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Verified on live `26.3` server (`0` errors). Use the Folia build (not the Paper build). |
| **SimpleUHC** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Live UHC gameplay verified on `26.3` (`0` errors). |
| **Void `2.9.0`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Verified on live `26.3` server (`0` errors). |
| **Sonar `2.1.55`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Anti-bot verification booted and ran cleanly on live `26.3` server (`0` errors). |
| **ImageFrame `2026.1.7.0`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Hooked ViaVersion and PlaceholderAPI cleanly on live `26.3` server (`0` errors). |
| **ItemEdit `4.0.2`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Hooked PlaceholderAPI cleanly on live `26.3` server (`0` errors). |
| **ItemTag `4.0.0`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Hooked PlaceholderAPI cleanly on live `26.3` server (`0` errors). |
| **RainSync `1.0.0`** | Native Paper/Folia | `26.3-9` | **VERIFIED_COMPATIBLE** | Enabled cleanly in sender mode on live `26.3` server (`0` errors). |
| **Essentials `2.22.0`** *(standard)* | Unmarked Paper/Spigot (`folia-supported: false`) | `alpha.5`, `26.3-2`, `26.3-3` | **EXPERIMENTAL_WORKING** | Works out of the box (`0` errors on `/gmc`, `/gms`, death/respawn, `/time day`, `/time night`, `/warp`, `/back`, `/fly`, `/flyspeed`, `/vanish`, `/invsee`, `/kit`, `/enderchest`, `/heal`, `/feed`, `/tps`). Still to test: cross-world/far-region `/warp`, `/home`, `/tpa`, `/weather`, and Vault economy. |
| **FastAsyncWorldEdit `2.16.3+44adc13`** *(Paper build)* | Paper NMS (`v26_3`) | `alpha.2` | **KNOWN_INCOMPATIBLE (Paper Build)** | Fails on `//wand` with `NoSuchFieldError: MinecraftServer.currentTick`. Needs a Folia build of WorldEdit/FAWE. |
| **Multiverse-Core `5.8.2`–`5.8.3`** | Single-threaded Paper/Spigot | `alpha.2`, `26.3-4` | **KNOWN_INCOMPATIBLE** | Crashes on `BlockSafety` cross-region `CraftBlock#getType()` (`TickThread`), fails player `/mv create` on off-global `createWorld()`, and calls unsupported sync `unloadWorld`. Add to `blocked-plugins` and use **[Worlds](https://modrinth.com/plugin/worlds-1)** instead. |

---

## 3. Next Plugins to Test

### Core
| Plugin | What to check |
| :--- | :--- |
| **Vault / VaultUnlocked** | Service hooks with LuckPerms + an economy plugin across regions. |
| **EssentialsX** *(remaining commands)* | Cross-world `/warp`, `/home`, `/tpa`, `/weather`, `/pay`, `/bal`. |
| **ProtocolLib** | MC 26.3 packet hooks under region ticking. |

### Cross-Play & Protocol
| Plugin | What to check |
| :--- | :--- |
| **Floodgate** | Geyser + LuckPerms UUID handling with a live Bedrock client. |
| **ViaRewind** | Older client connections across region transfers. |

### Worlds & Protection
| Plugin | What to check |
| :--- | :--- |
| **[Worlds](https://modrinth.com/plugin/worlds-1)** *(by TheNextLvl)* | `/world create` (void/flat/nether), spawns, teleports, and custom dimensions. |
| **WorldEdit** *(Folia build)* | `//wand`, `//pos1`, `//pos2`, `//set`, `//undo` inside a region and cross-region checks. |
| **WorldGuard** | Region flags (block edits, PvP, mob spawns, entry/exit) across region borders. |
| **GriefPrevention** *(Folia build)* | Claim creation, pistons, explosions, and trust checks across regions. |

### Gameplay & Utilities
| Plugin | What to check |
| :--- | :--- |
| **GrimAC** | Movement/combat checks across region transfers and MSPT cost. |
| **BlueMap** *(or Squaremap)* | Async chunk rendering with zero off-region chunk-read errors. |
| **QuickShop-Hikari** *(or ChestShop)* | Shop setup, display items across ticks, and Vault integration. |
| **DecentHolograms** | Hologram spawn/updates across regions. |
| **Citizens** | NPC spawning, AI ticking, and chunk load/unload safety. |
