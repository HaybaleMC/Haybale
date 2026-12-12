package io.haybale.bench;

import io.papermc.paper.threadedregions.RegionizedServerInitEvent;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Pure Paper/Folia-API multi-region performance benchmark plugin (HB-08).
 * Intentionally contains zero {@code io.haybale.*} references so the exact same JAR runs on
 * untouched Original Canvas as well as Haybale (compatibility disabled and enabled).
 * <p>
 * Only executes when {@code -Dhaybale.benchmark=true} is provided.
 */
public final class HaybaleBenchmarkPlugin extends JavaPlugin implements Listener {

    private static final boolean BENCHMARK_MODE = Boolean.getBoolean("haybale.benchmark");
    private static final int WARMUP_TICKS = Integer.getInteger("haybale.bench.warmupTicks", 100);
    private static final int MEASURE_TICKS = Integer.getInteger("haybale.bench.measureTicks", 300);
    private static final int ENTITIES_PER_REGION = Integer.getInteger("haybale.bench.entitiesPerRegion", 30);
    private static final int SCHED_OPS = Integer.getInteger("haybale.bench.schedOps", 1000);
    private static final String RUN_LABEL = System.getProperty("haybale.bench.label", "unknown");

    // 4 widely separated regions (3200 blocks apart -> guaranteed distinct ThreadedRegions)
    private static final int[][] REGION_CHUNKS = {
        {0, 0},
        {200, 0},
        {0, 200},
        {200, 200}
    };

    private final AtomicBoolean started = new AtomicBoolean(false);

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("HaybaleBenchmark enabled (benchmarkMode=" + BENCHMARK_MODE + ", label=" + RUN_LABEL + ")");
    }

    @EventHandler
    public void onServerInit(final RegionizedServerInitEvent event) {
        if (!BENCHMARK_MODE || !this.started.compareAndSet(false, true)) {
            return;
        }
        getLogger().info("[HB-08] Starting multi-region benchmark run '" + RUN_LABEL + "'...");
        Bukkit.getGlobalRegionScheduler().runDelayed(this, task -> startCoordinator(), 20L);
    }

    private void startCoordinator() {
        Bukkit.getAsyncScheduler().runNow(this, task -> {
            try {
                executeBenchmark();
            } catch (final Throwable thrown) {
                getLogger().severe("[HB-08] Benchmark failed: " + thrown);
                thrown.printStackTrace();
            } finally {
                Bukkit.getGlobalRegionScheduler().run(this, t -> Bukkit.shutdown());
            }
        });
    }

    private void executeBenchmark() throws Exception {
        final World overworld = Bukkit.getWorlds().get(0);
        final Location[] anchors = new Location[REGION_CHUNKS.length];
        final Entity[] sampleEntities = new Entity[REGION_CHUNKS.length];

        // 1. Load all 4 regions and spawn entities concurrently across regions
        for (int i = 0; i < REGION_CHUNKS.length; i++) {
            final int cx = REGION_CHUNKS[i][0];
            final int cz = REGION_CHUNKS[i][1];
            overworld.getChunkAtAsync(cx, cz).get(20, TimeUnit.SECONDS);
            anchors[i] = new Location(overworld, (cx << 4) + 8.5, 65.0, (cz << 4) + 8.5);
        }

        final CountDownLatch spawnLatch = new CountDownLatch(REGION_CHUNKS.length);
        for (int i = 0; i < REGION_CHUNKS.length; i++) {
            final int idx = i;
            final Location loc = anchors[i];
            Bukkit.getRegionScheduler().run(this, loc, t -> {
                try {
                    for (int e = 0; e < ENTITIES_PER_REGION; e++) {
                        final Location spawnLoc = loc.clone().add((e % 6) - 3.0, 0.0, (e / 6) - 2.5);
                        final Entity ent = overworld.spawnEntity(spawnLoc, EntityType.SHEEP);
                        if (e == 0) {
                            sampleEntities[idx] = ent;
                        }
                    }
                } finally {
                    spawnLatch.countDown();
                }
            });
        }
        if (!spawnLatch.await(30, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out spawning benchmark entities");
        }

        // 2. Warmup across all 4 regions
        runRegionTickPhases(anchors, WARMUP_TICKS, null);

        // 3. Measure concurrent region ticking + JVM CPU/Heap/GC telemetry
        final MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        final OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        final com.sun.management.OperatingSystemMXBean sunOsBean =
            (osBean instanceof com.sun.management.OperatingSystemMXBean s) ? s : null;

        final long gcCountStart = totalGcCount();
        final long gcTimeStartMs = totalGcTimeMs();
        final long cpuStartNs = sunOsBean != null ? sunOsBean.getProcessCpuTime() : -1L;
        final long wallStartNs = System.nanoTime();

        final AtomicLong heapSumBytes = new AtomicLong();
        final AtomicLong heapPeakBytes = new AtomicLong();
        final AtomicInteger heapSamples = new AtomicInteger();

        final long[][] tickDurationNanos = new long[REGION_CHUNKS.length][MEASURE_TICKS];
        final var heapSampler = Bukkit.getAsyncScheduler().runAtFixedRate(this, t -> {
            final long used = memoryBean.getHeapMemoryUsage().getUsed();
            heapSumBytes.addAndGet(used);
            heapSamples.incrementAndGet();
            heapPeakBytes.accumulateAndGet(used, Math::max);
        }, 0L, 100L, TimeUnit.MILLISECONDS);

        runRegionTickPhases(anchors, MEASURE_TICKS, tickDurationNanos);
        heapSampler.cancel();

        final long wallElapsedNs = System.nanoTime() - wallStartNs;
        final long cpuElapsedNs = sunOsBean != null ? (sunOsBean.getProcessCpuTime() - cpuStartNs) : -1L;
        final long gcCountDelta = totalGcCount() - gcCountStart;
        final long gcTimeDeltaMs = totalGcTimeMs() - gcTimeStartMs;

        // Collect Canvas/Folia per-region TPS & MSPT (5s & 15s) directly from active region tick threads
        double tps5sSum = 0.0;
        double tps15sSum = 0.0;
        double mspt5sSum = 0.0;
        int validTpsRegions = 0;
        for (final Location loc : anchors) {
            final CompletableFuture<double[]> regionStatsFut = new CompletableFuture<>();
            Bukkit.getRegionScheduler().run(this, loc, t -> {
                final double[] tps = Bukkit.getRegionTPS(loc);
                final double[] mspt = Bukkit.getServer().getRegionAverageTickTimes(loc);
                regionStatsFut.complete(new double[] {
                    tps != null && tps.length >= 1 ? tps[0] : -1.0,
                    tps != null && tps.length >= 2 ? tps[1] : -1.0,
                    mspt != null && mspt.length >= 1 ? mspt[0] : -1.0
                });
            });
            final double[] stats = regionStatsFut.get(10, TimeUnit.SECONDS);
            if (stats[0] >= 0.0) {
                tps5sSum += stats[0];
                tps15sSum += stats[1];
                mspt5sSum += stats[2];
                validTpsRegions++;
            }
        }
        final double avgTps5s = validTpsRegions > 0 ? tps5sSum / validTpsRegions : -1.0;
        final double avgTps15s = validTpsRegions > 0 ? tps15sSum / validTpsRegions : -1.0;
        final double avgMspt5s = validTpsRegions > 0 ? mspt5sSum / validTpsRegions : -1.0;

        // Flatten inter-tick wall intervals and compute p50/p95/p99
        final long[] allDurations = new long[REGION_CHUNKS.length * MEASURE_TICKS];
        int k = 0;
        for (int r = 0; r < REGION_CHUNKS.length; r++) {
            for (int t = 0; t < MEASURE_TICKS; t++) {
                allDurations[k++] = tickDurationNanos[r][t];
            }
        }
        Arrays.sort(allDurations);
        final double tickMeanMs = Arrays.stream(allDurations).average().orElse(0.0) / 1_000_000.0;
        final double tickP50Ms = percentile(allDurations, 0.50) / 1_000_000.0;
        final double tickP95Ms = percentile(allDurations, 0.95) / 1_000_000.0;
        final double tickP99Ms = percentile(allDurations, 0.99) / 1_000_000.0;

        // 4. Measure plugin scheduling overhead (ns/op)
        final double regionSchedNsPerOp = measureRegionSchedulingOverhead(anchors[0]);
        final double asyncSchedNsPerOp = measureAsyncSchedulingOverhead();
        final double entitySchedNsPerOp = measureEntitySchedulingOverhead(sampleEntities[0]);
        final double legacyAsyncNsPerOp = measureLegacyAsyncOverhead();
        final double legacySyncNsPerOp = measureLegacyOnRegionSyncOverhead(anchors[0]);

        final int processors = Runtime.getRuntime().availableProcessors();
        final double cpuPercent = (cpuElapsedNs >= 0 && wallElapsedNs > 0)
            ? (100.0 * cpuElapsedNs / (double) wallElapsedNs) / processors
            : -1.0;
        final double cpuCoresUsed = (cpuElapsedNs >= 0 && wallElapsedNs > 0)
            ? (double) cpuElapsedNs / (double) wallElapsedNs
            : -1.0;
        final double avgHeapMb = heapSamples.get() > 0
            ? (heapSumBytes.get() / (double) heapSamples.get()) / (1024.0 * 1024.0)
            : 0.0;
        final double peakHeapMb = heapPeakBytes.get() / (1024.0 * 1024.0);

        final String report = String.format(Locale.ROOT, """
            label=%s
            brand=%s
            regions=%d
            entitiesPerRegion=%d
            warmupTicks=%d
            measureTicks=%d
            wallSeconds=%.3f
            tps5sAvg=%.3f
            tps15sAvg=%.3f
            serverMspt5sAvg=%.3f
            regionTickIntervalMeanMs=%.3f
            regionTickIntervalP50Ms=%.3f
            regionTickIntervalP95Ms=%.3f
            regionTickIntervalP99Ms=%.3f
            cpuPercentTotal=%.2f
            cpuCoresAvg=%.3f
            heapAvgMb=%.2f
            heapPeakMb=%.2f
            gcCount=%d
            gcTimeMs=%d
            schedRegionNsPerOp=%.1f
            schedAsyncNsPerOp=%.1f
            schedEntityNsPerOp=%.1f
            schedLegacyAsyncNsPerOp=%.1f
            schedLegacySyncOnRegionNsPerOp=%.1f
            """,
            RUN_LABEL,
            Bukkit.getName(),
            REGION_CHUNKS.length,
            ENTITIES_PER_REGION,
            WARMUP_TICKS,
            MEASURE_TICKS,
            wallElapsedNs / 1_000_000_000.0,
            avgTps5s,
            avgTps15s,
            avgMspt5s,
            tickMeanMs,
            tickP50Ms,
            tickP95Ms,
            tickP99Ms,
            cpuPercent,
            cpuCoresUsed,
            avgHeapMb,
            peakHeapMb,
            gcCountDelta,
            gcTimeDeltaMs,
            regionSchedNsPerOp,
            asyncSchedNsPerOp,
            entitySchedNsPerOp,
            legacyAsyncNsPerOp,
            legacySyncNsPerOp
        );

        Files.writeString(Path.of("haybale-benchmark-results.properties"), report, StandardCharsets.UTF_8);
        getLogger().info("[HB-08] Benchmark '" + RUN_LABEL + "' complete:\n" + report);
    }

    private void runRegionTickPhases(final Location[] anchors, final int ticks, final long[][] outDurations) throws Exception {
        final CountDownLatch done = new CountDownLatch(anchors.length);
        for (int i = 0; i < anchors.length; i++) {
            final int idx = i;
            final Location loc = anchors[i];
            final AtomicInteger counter = new AtomicInteger(0);
            final AtomicLong lastTickNs = new AtomicLong(0L);

            Bukkit.getRegionScheduler().runAtFixedRate(this, loc, scheduled -> {
                final long now = System.nanoTime();
                final long prev = lastTickNs.getAndSet(now);
                final int step = counter.getAndIncrement();
                if (outDurations != null && step > 0 && step <= ticks) {
                    outDurations[idx][step - 1] = now - prev;
                }
                if (step >= ticks) {
                    scheduled.cancel();
                    done.countDown();
                }
            }, 1L, 1L);
        }
        if (!done.await(120, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for region tick phase (" + ticks + " ticks)");
        }
    }

    private double measureRegionSchedulingOverhead(final Location loc) throws Exception {
        final CompletableFuture<Double> fut = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, loc, t -> {
            final List<io.papermc.paper.threadedregions.scheduler.ScheduledTask> created = new ArrayList<>(SCHED_OPS);
            final long start = System.nanoTime();
            for (int i = 0; i < SCHED_OPS; i++) {
                created.add(Bukkit.getRegionScheduler().runDelayed(this, loc, st -> {}, 200L));
            }
            final long elapsed = System.nanoTime() - start;
            for (final var st : created) {
                st.cancel();
            }
            fut.complete(elapsed / (double) SCHED_OPS);
        });
        return fut.get(15, TimeUnit.SECONDS);
    }

    private double measureAsyncSchedulingOverhead() {
        final List<io.papermc.paper.threadedregions.scheduler.ScheduledTask> created = new ArrayList<>(SCHED_OPS);
        final long start = System.nanoTime();
        for (int i = 0; i < SCHED_OPS; i++) {
            created.add(Bukkit.getAsyncScheduler().runDelayed(this, st -> {}, 60L, TimeUnit.SECONDS));
        }
        final long elapsed = System.nanoTime() - start;
        for (final var st : created) {
            st.cancel();
        }
        return elapsed / (double) SCHED_OPS;
    }

    private double measureEntitySchedulingOverhead(final Entity entity) {
        if (entity == null) {
            return -1.0;
        }
        final List<io.papermc.paper.threadedregions.scheduler.ScheduledTask> created = new ArrayList<>(SCHED_OPS);
        final long start = System.nanoTime();
        for (int i = 0; i < SCHED_OPS; i++) {
            final var st = entity.getScheduler().runDelayed(this, t -> {}, null, 200L);
            if (st != null) {
                created.add(st);
            }
        }
        final long elapsed = System.nanoTime() - start;
        for (final var st : created) {
            st.cancel();
        }
        return elapsed / (double) SCHED_OPS;
    }

    @SuppressWarnings("deprecation")
    private double measureLegacyAsyncOverhead() {
        try {
            final List<org.bukkit.scheduler.BukkitTask> created = new ArrayList<>(SCHED_OPS);
            final long start = System.nanoTime();
            for (int i = 0; i < SCHED_OPS; i++) {
                created.add(Bukkit.getScheduler().runTaskLaterAsynchronously(this, () -> {}, 1200L));
            }
            final long elapsed = System.nanoTime() - start;
            for (final var bt : created) {
                bt.cancel();
            }
            return elapsed / (double) SCHED_OPS;
        } catch (final UnsupportedOperationException unsupported) {
            return -1.0;
        }
    }

    @SuppressWarnings("deprecation")
    private double measureLegacyOnRegionSyncOverhead(final Location loc) throws Exception {
        final CompletableFuture<Double> fut = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, loc, t -> {
            try {
                final List<org.bukkit.scheduler.BukkitTask> created = new ArrayList<>(SCHED_OPS);
                final long start = System.nanoTime();
                for (int i = 0; i < SCHED_OPS; i++) {
                    created.add(Bukkit.getScheduler().runTaskLater(this, () -> {}, 200L));
                }
                final long elapsed = System.nanoTime() - start;
                for (final var bt : created) {
                    bt.cancel();
                }
                fut.complete(elapsed / (double) SCHED_OPS);
            } catch (final UnsupportedOperationException unsupported) {
                fut.complete(-1.0);
            }
        });
        return fut.get(15, TimeUnit.SECONDS);
    }

    private static long totalGcCount() {
        long sum = 0L;
        for (final GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            final long c = bean.getCollectionCount();
            if (c > 0) {
                sum += c;
            }
        }
        return sum;
    }

    private static long totalGcTimeMs() {
        long sum = 0L;
        for (final GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            final long t = bean.getCollectionTime();
            if (t > 0) {
                sum += t;
            }
        }
        return sum;
    }

    private static long percentile(final long[] sorted, final double p) {
        if (sorted.length == 0) {
            return 0L;
        }
        final int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(p * sorted.length) - 1));
        return sorted[idx];
    }
}
