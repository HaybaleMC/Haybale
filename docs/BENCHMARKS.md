# Benchmarks

## Setup

- **Baseline:** Upstream Canvas `7b8da22c` (Minecraft `26.3`, Paper `d03ab77e`)
- **Java:** Oracle JDK `25.0.1+8-LTS-27` (`-Xms2G -Xmx2G -XX:+UseG1GC`)
- **OS:** Windows 11 (`amd64`)
- **Test plugin:** `haybale-benchmark-plugin` (standard Paper/Folia APIs only, no `io.haybale.*` calls):
  - 4 Overworld regions (`(0,0)`, `(200,0)`, `(0,200)`, `(200,200)`, 3,200 blocks apart)
  - 30 entities per region (120 total)
  - 100 warmup ticks + 300 measured ticks per region (1,200 samples per run)
  - 1,000-op scheduling loops for `RegionScheduler`, `AsyncScheduler`, `EntityScheduler`, and (when enabled) bridged `BukkitScheduler` async and sync calls

## 3-Way Comparison

| Metric | Upstream Canvas (`7b8da22c`) | Haybale (Compat Off) | Haybale (Compat On) |
| :--- | ---: | ---: | ---: |
| **Wall Time (300 ticks)** | 15.054 s | 15.052 s | 15.053 s |
| **Effective TPS (`300 / wallSeconds`)** | 19.93 TPS | 19.93 TPS | 19.93 TPS |
| **Region Tick Interval Mean** | 49.992 ms | 49.998 ms | 49.989 ms |
| **Region Tick Interval p50** | 49.974 ms | 50.006 ms | 49.981 ms |
| **Region Tick Interval p95** | 51.258 ms | 51.360 ms | 51.374 ms |
| **Region Tick Interval p99** | 51.602 ms | 51.787 ms | 51.694 ms |
| **CPU Usage (% total / avg cores)** | 0.93% (0.111 cores) | 0.79% (0.094 cores) | 1.04% (0.125 cores) |
| **Heap Usage (Avg / Peak MB)** | 952.38 / 960.00 MB | 651.13 / 659.00 MB | 720.10 / 727.50 MB |
| **GC Pauses (Count / Total ms)** | 0 / 0 ms | 0 / 0 ms | 0 / 0 ms |
| **Folia `RegionScheduler`** | 3,993.2 ns/op | 1,793.6 ns/op | 1,024.6 ns/op |
| **Folia `AsyncScheduler`** | 2,683.5 ns/op | 1,856.6 ns/op | 3,797.2 ns/op |
| **Folia `EntityScheduler`** | 2,126.8 ns/op | 2,191.8 ns/op | 1,228.2 ns/op |
| **Legacy `BukkitScheduler` Async** | Throws | Rejected | 5,302.1 ns/op (~5.3 µs) |
| **Legacy `BukkitScheduler` Sync (On-Region)** | Throws | Rejected | 6,128.8 ns/op (~6.1 µs) |

## Notes

1. **No tick-loop slowdown:** TPS (`19.93`), mean tick interval (`~50.00 ms`), p50 (`~50.00 ms`), p95 (`~51.3 ms`), and p99 (`~51.7 ms`) match upstream Canvas within normal OS timer jitter (~0.1–0.2 ms).
2. **No error-tracking overhead on normal ticks:** Failure tracking only runs when something throws, so normal ticking does zero extra stack walks or allocations (`gcCount = 0`).
3. **Legacy scheduler bridge cost:** Roughly ~5.3 µs/op for async tasks and ~6.1 µs/op for on-region sync tasks on top of Folia's schedulers.
4. **Per-region TPS/MSPT check:** Sampling `getRegionTPS` and `getRegionAverageTickTimes` directly on each active region (compat enabled) gave **`20.000` TPS** (5s & 15s avg) and **`0.201 ms` MSPT** (`0` GC pauses).

## `v26.3-4` Re-Run

Re-run on `v26.3-4` after adding unsupported API tracking, global-tick time/weather dispatch, legacy `teleportAsync` forwarding, per-bridge toggles, and `/haybale diagnostics report` (same 4-region, 120-entity, 300-tick test):

| Metric | Haybale `26.3-4` (Compat Off) | Haybale `26.3-4` (Compat On) |
| :--- | ---: | ---: |
| **Wall Time (300 ticks)** | 15.056 s | 15.056 s |
| **Active-Region TPS (5s / 15s avg)** | 20.000 / 20.000 TPS | 19.993 / 20.002 TPS |
| **Active-Region MSPT (5s avg)** | 0.266 ms | 0.386 ms |
| **Region Tick Interval Mean** | 49.995 ms | 49.987 ms |
| **Region Tick Interval p50 / p99** | 46.938 / 64.714 ms | 47.067 / 63.550 ms |
| **CPU Usage (% total / avg cores)** | 0.78% (0.093 cores) | 0.82% (0.099 cores) |
| **GC Pauses (Count / Total ms)** | 0 / 0 ms | 0 / 0 ms |
| **Folia `RegionScheduler` / `AsyncScheduler` / `EntityScheduler`** | 6.38 / 2.07 / 3.29 µs/op | 2.77 / 2.13 / 1.70 µs/op |
| **Legacy `BukkitScheduler` Async / On-Region Sync** | Rejected | 10.08 / 6.56 µs/op |

Same `15.056 s` wall time, `~20.00 TPS`, `< 0.4 ms` active-region MSPT, `0` GC pauses, and `+0.006` cores CPU difference.

## How to Run

```powershell
.\gradlew.bat createPaperclipJar :haybale-benchmark-plugin:jar
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-disabled"
powershell -ExecutionPolicy Bypass -File .\scripts\run-benchmarks.ps1 -ServerJar "canvas-server/build/libs/haybale-26.3-dev.jar" -Label "haybale-compat-enabled" -EnableCompat
```
