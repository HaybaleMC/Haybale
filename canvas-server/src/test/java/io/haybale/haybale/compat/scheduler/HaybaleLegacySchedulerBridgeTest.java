package io.haybale.haybale.compat.scheduler;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.threadedregions.scheduler.FoliaAsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.FoliaGlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import io.haybale.haybale.compat.PluginCompatibilityDecision;
import io.haybale.haybale.compat.PluginCompatibilityStatus;
import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.World;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleLegacySchedulerBridgeTest {

    @Test
    void testStrictFallbackRejectsBothSyncAndAsyncAndRecordsDiagnostics() {
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin plugin = mockPlugin("LegacyPlugin", true);
        registerPlugin(registry, "LegacyPlugin");

        final HaybaleCompatibilityConfig strict = HaybaleCompatibilityConfig.strictFallback();
        final HaybaleLegacySchedulerBridge bridge = newBridge(
            new FoliaAsyncScheduler(),
            new FoliaGlobalRegionScheduler(),
            new FakeRegionScheduler(),
            null,
            strict,
            registry
        );

        assertThrows(UnsupportedOperationException.class, () -> bridge.scheduleAsync(plugin, (Runnable) () -> {}, 0L, -1L));
        assertThrows(UnsupportedOperationException.class, () -> bridge.scheduleSync(plugin, (Runnable) () -> {}, 1L, -1L));

        // Cancellation must be a safe no-op, never throwing on plugin shutdown
        bridge.cancelTask(999);
        bridge.cancelTasks(plugin);

        final HaybaleCompatibilityRegistry.PluginRecord rec = registry.getRecord("LegacyPlugin").orElseThrow();
        assertEquals(2L, rec.schedulerErrors());
        assertEquals(2L, rec.totalFailures());
    }

    @Test
    void testAsyncBridgeImmediateDelayedRepeatingAndCancellation() throws Exception {
        final FoliaAsyncScheduler asyncScheduler = new FoliaAsyncScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin plugin = mockPlugin("AsyncPlugin", true);
        registerPlugin(registry, "AsyncPlugin");

        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("AsyncPlugin"),
            Set.of(),
            false,
            true,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        );
        final HaybaleLegacySchedulerBridge bridge = newBridge(
            asyncScheduler,
            new FoliaGlobalRegionScheduler(),
            new FakeRegionScheduler(),
            null,
            config,
            registry
        );

        // 1. Immediate async task
        final CountDownLatch immediateLatch = new CountDownLatch(1);
        final BukkitTask immediate = bridge.scheduleAsync(plugin, (Runnable) immediateLatch::countDown, 0L, -1L);
        assertFalse(immediate.isSync());
        assertEquals(plugin, immediate.getOwner());
        assertTrue(immediateLatch.await(5, TimeUnit.SECONDS));

        // 2. Repeating async task with self-cancellation via Consumer<BukkitTask>
        final AtomicInteger runs = new AtomicInteger();
        final CountDownLatch repeatDone = new CountDownLatch(1);
        final BukkitTask repeating = bridge.scheduleAsync(plugin, (Consumer<BukkitTask>) task -> {
            if (runs.incrementAndGet() >= 2) {
                task.cancel();
                repeatDone.countDown();
            }
        }, 0L, 1L);
        assertTrue(repeatDone.await(5, TimeUnit.SECONDS));
        assertTrue(repeating.isCancelled());
        assertFalse(bridge.isQueued(repeating.getTaskId()));

        // 3. Delayed task cancelled before execution via cancelTasks(plugin)
        final AtomicBoolean ran = new AtomicBoolean(false);
        final BukkitTask delayed = bridge.scheduleAsync(plugin, (Runnable) () -> ran.set(true), 200L, -1L);
        assertTrue(bridge.isQueued(delayed.getTaskId()));
        bridge.cancelTasks(plugin);
        assertTrue(delayed.isCancelled());
        assertFalse(bridge.isQueued(delayed.getTaskId()));
        assertFalse(ran.get());
    }

    @Test
    void testCallerRegionOrRejectEstablishesOwnershipOrRejectsOffRegion() {
        final FakeRegionScheduler fakeRegion = new FakeRegionScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin plugin = mockPlugin("RegionPlugin", true);
        registerPlugin(registry, "RegionPlugin");

        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("RegionPlugin"),
            Set.of(),
            false,
            true,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_REJECT,
            Set.of(),
            true,
            25
        );

        final AtomicReference<HaybaleLegacySchedulerBridge.RegionAnchor> currentAnchor = new AtomicReference<>(null);
        final HaybaleLegacySchedulerBridge bridge = new HaybaleLegacySchedulerBridge(
            FoliaAsyncScheduler::new,
            FoliaGlobalRegionScheduler::new,
            () -> fakeRegion,
            currentAnchor::get,
            () -> config,
            registry
        );

        // Off-region (async or global thread) MUST be rejected
        assertThrows(UnsupportedOperationException.class, () -> bridge.scheduleSync(plugin, (Runnable) () -> {}, 1L, -1L));
        assertEquals(1L, registry.getRecord("RegionPlugin").orElseThrow().schedulerErrors());

        // On concrete region thread -> scheduled onto RegionScheduler at caller's region anchor
        final World world = Mockito.mock(World.class);
        currentAnchor.set(new HaybaleLegacySchedulerBridge.RegionAnchor(world, 12, -4));

        final AtomicBoolean executed = new AtomicBoolean(false);
        final BukkitTask task = bridge.scheduleSync(plugin, (Runnable) () -> executed.set(true), 1L, -1L);
        assertTrue(task.isSync());
        assertTrue(bridge.isQueued(task.getTaskId()));
        assertEquals(1, fakeRegion.scheduled.size());
        assertEquals(12, fakeRegion.scheduled.get(0).chunkX);
        assertEquals(-4, fakeRegion.scheduled.get(0).chunkZ);

        fakeRegion.runAll();
        assertTrue(executed.get());
        assertFalse(bridge.isQueued(task.getTaskId()));
    }

    @Test
    void testExplicitGlobalOnlyApprovesOnlyListedPluginsAndSupportsCallSyncMethod() throws Exception {
        final FoliaGlobalRegionScheduler global = new FoliaGlobalRegionScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin approved = mockPlugin("ApprovedGlobal", true);
        final Plugin unapproved = mockPlugin("UnapprovedGlobal", true);
        registerPlugin(registry, "ApprovedGlobal");
        registerPlugin(registry, "UnapprovedGlobal");

        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("ApprovedGlobal", "UnapprovedGlobal"),
            Set.of(),
            false,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.EXPLICIT_GLOBAL_ONLY,
            Set.of("ApprovedGlobal"),
            true,
            25
        );
        final HaybaleLegacySchedulerBridge bridge = newBridge(
            new FoliaAsyncScheduler(),
            global,
            new FakeRegionScheduler(),
            null,
            config,
            registry
        );

        // Unapproved plugin rejected
        assertThrows(UnsupportedOperationException.class, () -> bridge.scheduleSync(unapproved, (Runnable) () -> {}, 1L, -1L));
        assertEquals(1L, registry.getRecord("UnapprovedGlobal").orElseThrow().schedulerErrors());

        // Approved plugin executes on GlobalRegionScheduler via callSyncMethod
        final Future<String> future = bridge.callSyncMethod(approved, () -> "ok-from-global");
        assertFalse(future.isDone());
        global.tick();
        assertTrue(future.isDone());
        assertEquals("ok-from-global", future.get(1, TimeUnit.SECONDS));
    }

    @Test
    void testCallerRegionOrExplicitGlobalPrefersCallerRegionThenFallsBackForApprovedOnly() {
        final FoliaGlobalRegionScheduler global = new FoliaGlobalRegionScheduler();
        final FakeRegionScheduler fakeRegion = new FakeRegionScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin approved = mockPlugin("HybridPlugin", true);
        final Plugin unapproved = mockPlugin("UnapprovedHybrid", true);
        registerPlugin(registry, "HybridPlugin");
        registerPlugin(registry, "UnapprovedHybrid");

        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.ALLOW_UNMARKED,
            Set.of(),
            Set.of(),
            true,
            true,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_EXPLICIT_GLOBAL,
            Set.of("HybridPlugin"),
            true,
            25
        );

        final AtomicReference<HaybaleLegacySchedulerBridge.RegionAnchor> currentAnchor = new AtomicReference<>(null);
        final HaybaleLegacySchedulerBridge bridge = new HaybaleLegacySchedulerBridge(
            FoliaAsyncScheduler::new,
            () -> global,
            () -> fakeRegion,
            currentAnchor::get,
            () -> config,
            registry
        );

        // 1. Off-region + unapproved -> rejected
        assertThrows(UnsupportedOperationException.class, () -> bridge.scheduleSync(unapproved, (Runnable) () -> {}, 1L, -1L));
        assertEquals(1L, registry.getRecord("UnapprovedHybrid").orElseThrow().schedulerErrors());

        // 2. Off-region + approved -> falls back to GlobalRegionScheduler
        final AtomicBoolean globalRan = new AtomicBoolean(false);
        bridge.scheduleSync(approved, (Runnable) () -> globalRan.set(true), 1L, -1L);
        assertEquals(0, fakeRegion.scheduled.size());
        global.tick();
        assertTrue(globalRan.get());

        // 3. On concrete region thread -> BOTH approved and unapproved route to caller's owning RegionScheduler (NOT global!)
        final World world = Mockito.mock(World.class);
        currentAnchor.set(new HaybaleLegacySchedulerBridge.RegionAnchor(world, -3, 4));
        final AtomicBoolean regionRanApproved = new AtomicBoolean(false);
        final AtomicBoolean regionRanUnapproved = new AtomicBoolean(false);
        bridge.scheduleSync(approved, (Runnable) () -> regionRanApproved.set(true), 1L, -1L);
        bridge.scheduleSync(unapproved, (Runnable) () -> regionRanUnapproved.set(true), 1L, -1L);
        assertEquals(2, fakeRegion.scheduled.size());
        global.tick();
        assertFalse(regionRanApproved.get());
        assertFalse(regionRanUnapproved.get());
        fakeRegion.runAll();
        assertTrue(regionRanApproved.get());
        assertTrue(regionRanUnapproved.get());
    }

    @Test
    void testCallerRegionOrGlobalUsesCallerRegionAndFallsBackToGlobalWithoutAllowlist() {
        final FoliaGlobalRegionScheduler global = new FoliaGlobalRegionScheduler();
        final FakeRegionScheduler fakeRegion = new FakeRegionScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final Plugin plugin = mockPlugin("ZeroConfigPlugin", true);
        registerPlugin(registry, "ZeroConfigPlugin");

        // Uses default config directly (empty globalSyncApprovedPlugins)
        final HaybaleCompatibilityConfig config = HaybaleCompatibilityConfig.defaults();
        final AtomicReference<HaybaleLegacySchedulerBridge.RegionAnchor> currentAnchor = new AtomicReference<>(null);
        final HaybaleLegacySchedulerBridge bridge = new HaybaleLegacySchedulerBridge(
            FoliaAsyncScheduler::new,
            () -> global,
            () -> fakeRegion,
            currentAnchor::get,
            () -> config,
            registry
        );

        // Off-region (e.g. onEnable / async) -> falls back to GlobalRegionScheduler without manual config entry
        final AtomicBoolean globalRan = new AtomicBoolean(false);
        bridge.scheduleSync(plugin, (Runnable) () -> globalRan.set(true), 1L, -1L);
        assertEquals(0, fakeRegion.scheduled.size());
        global.tick();
        assertTrue(globalRan.get());

        // On concrete region thread -> routes to caller's owning RegionScheduler (NOT global)
        final World world = Mockito.mock(World.class);
        currentAnchor.set(new HaybaleLegacySchedulerBridge.RegionAnchor(world, 5, -2));
        final AtomicBoolean regionRan = new AtomicBoolean(false);
        bridge.scheduleSync(plugin, (Runnable) () -> regionRan.set(true), 1L, -1L);
        assertEquals(1, fakeRegion.scheduled.size());
        global.tick();
        assertFalse(regionRan.get());
        fakeRegion.runAll();
        assertTrue(regionRan.get());
    }

    @Test
    void testDisabledPluginRejectedAndPendingTasksStopExecutingOnDisable() {
        final FoliaGlobalRegionScheduler global = new FoliaGlobalRegionScheduler();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final AtomicBoolean enabled = new AtomicBoolean(true);
        final Plugin plugin = mockPlugin("LifecyclePlugin", enabled);
        registerPlugin(registry, "LifecyclePlugin");

        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("LifecyclePlugin"),
            Set.of(),
            false,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.EXPLICIT_GLOBAL_ONLY,
            Set.of("LifecyclePlugin"),
            true,
            25
        );
        final HaybaleLegacySchedulerBridge bridge = newBridge(
            new FoliaAsyncScheduler(),
            global,
            new FakeRegionScheduler(),
            null,
            config,
            registry
        );

        final AtomicInteger runs = new AtomicInteger();
        final BukkitTask task = bridge.scheduleSync(plugin, (Runnable) runs::incrementAndGet, 1L, 1L);
        global.tick();
        assertEquals(1, runs.get());

        // Simulate plugin disable
        enabled.set(false);
        bridge.cancelTasks(plugin);
        global.tick();
        assertEquals(1, runs.get());
        assertTrue(task.isCancelled());

        // Attempting to schedule while disabled throws IllegalPluginAccessException
        assertThrows(IllegalPluginAccessException.class, () -> bridge.scheduleSync(plugin, (Runnable) () -> {}, 1L, -1L));
    }

    private static HaybaleLegacySchedulerBridge newBridge(
        final FoliaAsyncScheduler async,
        final FoliaGlobalRegionScheduler global,
        final RegionScheduler region,
        final HaybaleLegacySchedulerBridge.RegionAnchor anchor,
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        return new HaybaleLegacySchedulerBridge(
            () -> async,
            () -> global,
            () -> region,
            () -> anchor,
            () -> config,
            registry
        );
    }

    private static void registerPlugin(final HaybaleCompatibilityRegistry registry, final String name) {
        registry.recordEvaluation(
            name,
            name + " v1.0",
            "1.0",
            false,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, "test", false)
        );
    }

    private static Plugin mockPlugin(final String name, final boolean enabled) {
        return mockPlugin(name, new AtomicBoolean(enabled));
    }

    private static Plugin mockPlugin(final String name, final AtomicBoolean enabled) {
        final Plugin plugin = Mockito.mock(Plugin.class);
        final PluginMeta meta = Mockito.mock(PluginMeta.class);
        Mockito.when(meta.getDisplayName()).thenReturn(name + " v1.0");
        Mockito.when(plugin.getName()).thenReturn(name);
        Mockito.when(plugin.getPluginMeta()).thenReturn(meta);
        Mockito.when(plugin.isEnabled()).thenAnswer(inv -> enabled.get());
        Mockito.when(plugin.getLogger()).thenReturn(Logger.getLogger(name));
        return plugin;
    }

    private static final class FakeRegionScheduler implements RegionScheduler {
        record Entry(World world, int chunkX, int chunkZ, Consumer<ScheduledTask> consumer, FakeScheduledTask task) {
        }

        final List<Entry> scheduled = new ArrayList<>();

        void runAll() {
            final List<Entry> snapshot = new ArrayList<>(this.scheduled);
            this.scheduled.clear();
            for (final Entry e : snapshot) {
                if (!e.task.isCancelled()) {
                    e.consumer.accept(e.task);
                }
            }
        }

        @Override
        public void execute(final Plugin plugin, final World world, final int chunkX, final int chunkZ, final Runnable run) {
            this.runDelayed(plugin, world, chunkX, chunkZ, t -> run.run(), 1L);
        }

        @Override
        public ScheduledTask run(final Plugin plugin, final World world, final int chunkX, final int chunkZ, final Consumer<ScheduledTask> task) {
            return this.runDelayed(plugin, world, chunkX, chunkZ, task, 1L);
        }

        @Override
        public ScheduledTask runDelayed(final Plugin plugin, final World world, final int chunkX, final int chunkZ, final Consumer<ScheduledTask> task, final long delayTicks) {
            final FakeScheduledTask st = new FakeScheduledTask(plugin, false);
            this.scheduled.add(new Entry(world, chunkX, chunkZ, task, st));
            return st;
        }

        @Override
        public ScheduledTask runAtFixedRate(final Plugin plugin, final World world, final int chunkX, final int chunkZ, final Consumer<ScheduledTask> task, final long initialDelayTicks, final long periodTicks) {
            final FakeScheduledTask st = new FakeScheduledTask(plugin, true);
            this.scheduled.add(new Entry(world, chunkX, chunkZ, task, st));
            return st;
        }
    }

    private static final class FakeScheduledTask implements ScheduledTask {
        private final Plugin plugin;
        private final boolean repeating;
        private volatile ExecutionState state = ExecutionState.IDLE;

        FakeScheduledTask(final Plugin plugin, final boolean repeating) {
            this.plugin = plugin;
            this.repeating = repeating;
        }

        @Override
        public Plugin getOwningPlugin() {
            return this.plugin;
        }

        @Override
        public boolean isRepeatingTask() {
            return this.repeating;
        }

        @Override
        public CancelledState cancel() {
            this.state = ExecutionState.CANCELLED;
            return CancelledState.CANCELLED_BY_CALLER;
        }

        @Override
        public ExecutionState getExecutionState() {
            return this.state;
        }
    }
}
