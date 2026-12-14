package io.haybale.haybale.compat.scheduler;

import ca.spottedleaf.moonrise.common.util.TickThread;
import com.google.common.base.Preconditions;
import io.papermc.paper.threadedregions.ThreadedRegionizer;
import io.papermc.paper.threadedregions.TickRegionScheduler;
import io.papermc.paper.threadedregions.TickRegions;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Policy-governed compatibility bridge between legacy {@link org.bukkit.scheduler.BukkitScheduler}
 * calls and Folia's region-aware schedulers.
 * <p>
 * Concurrency & safety invariants:
 * <ul>
 *   <li>Async Bukkit tasks map cleanly to {@link AsyncScheduler} when {@code legacy-async-bridge} is enabled.</li>
 *   <li>Synchronous Bukkit tasks are NEVER blindly routed to {@link GlobalRegionScheduler}.</li>
 *   <li>Under {@code CALLER_REGION_OR_REJECT}, sync tasks are only scheduled when invoked on an owning
 *       region tick thread (anchored to that region's center chunk); off-region calls are rejected.</li>
 *   <li>Under {@code EXPLICIT_GLOBAL_ONLY}, sync tasks route to {@link GlobalRegionScheduler} only for
 *       plugins explicitly listed in {@code global-sync-approved-plugins}; all others are rejected.</li>
 *   <li>All Folia/Canvas {@link TickThread} ownership checks remain unconditionally enforced.</li>
 * </ul>
 */
@NullMarked
public final class HaybaleLegacySchedulerBridge {

    public static final long MILLIS_PER_TICK = 50L;

    public record RegionAnchor(World world, int chunkX, int chunkZ) {
    }

    private static volatile @Nullable HaybaleLegacySchedulerBridge serverInstance;

    private final Supplier<AsyncScheduler> asyncSchedulerSupplier;
    private final Supplier<GlobalRegionScheduler> globalSchedulerSupplier;
    private final Supplier<RegionScheduler> regionSchedulerSupplier;
    private final Supplier<@Nullable RegionAnchor> currentRegionSupplier;
    private final Supplier<HaybaleCompatibilityConfig> configSupplier;
    private final HaybaleCompatibilityRegistry registry;

    private final AtomicInteger nextTaskId = new AtomicInteger(1);
    private final ConcurrentHashMap<Integer, BridgedBukkitTask> tasksById = new ConcurrentHashMap<>();

    public HaybaleLegacySchedulerBridge(
        final Supplier<AsyncScheduler> asyncSchedulerSupplier,
        final Supplier<GlobalRegionScheduler> globalSchedulerSupplier,
        final Supplier<RegionScheduler> regionSchedulerSupplier,
        final Supplier<@Nullable RegionAnchor> currentRegionSupplier,
        final Supplier<HaybaleCompatibilityConfig> configSupplier,
        final HaybaleCompatibilityRegistry registry
    ) {
        this.asyncSchedulerSupplier = Objects.requireNonNull(asyncSchedulerSupplier, "asyncSchedulerSupplier");
        this.globalSchedulerSupplier = Objects.requireNonNull(globalSchedulerSupplier, "globalSchedulerSupplier");
        this.regionSchedulerSupplier = Objects.requireNonNull(regionSchedulerSupplier, "regionSchedulerSupplier");
        this.currentRegionSupplier = Objects.requireNonNull(currentRegionSupplier, "currentRegionSupplier");
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    public static HaybaleLegacySchedulerBridge getServerInstance() {
        HaybaleLegacySchedulerBridge instance = serverInstance;
        if (instance == null) {
            synchronized (HaybaleLegacySchedulerBridge.class) {
                instance = serverInstance;
                if (instance == null) {
                    instance = new HaybaleLegacySchedulerBridge(
                        Bukkit::getAsyncScheduler,
                        Bukkit::getGlobalRegionScheduler,
                        Bukkit::getRegionScheduler,
                        HaybaleLegacySchedulerBridge::resolveCurrentRegionAnchor,
                        HaybaleCompatibilityManager::getConfig,
                        HaybaleCompatibilityManager.getRegistry()
                    );
                    serverInstance = instance;
                }
            }
        }
        return instance;
    }

    private static @Nullable RegionAnchor resolveCurrentRegionAnchor() {
        final ThreadedRegionizer.ThreadedRegion<TickRegions.TickRegionData, TickRegions.TickRegionSectionData> region =
            TickRegionScheduler.getCurrentRegion();
        if (region == null) {
            return null;
        }
        final ChunkPos center = region.getCenterChunk();
        if (center == null || region.regioniser == null || region.regioniser.world == null) {
            return null;
        }
        return new RegionAnchor(region.regioniser.world.getWorld(), center.x(), center.z());
    }

    public BukkitTask scheduleAsync(
        final Plugin plugin,
        final Object runnableOrConsumer,
        final long delayTicks,
        final long periodTicks
    ) {
        validate(plugin, runnableOrConsumer);
        final HaybaleCompatibilityConfig config = this.configSupplier.get();

        if (!config.enabled() || !config.legacyAsyncSchedulerBridge()) {
            throw rejectUnsupported(
                plugin,
                "Legacy BukkitScheduler async task rejected for '" + plugin.getName()
                    + "' (compatibility.enabled=" + config.enabled()
                    + ", scheduler.legacy-async-bridge=" + config.legacyAsyncSchedulerBridge()
                    + "). Migrate to Server#getAsyncScheduler() or enable legacy-async-bridge in config/haybale.yml.",
                config
            );
        }

        final long clampedDelay = Math.max(0L, delayTicks);
        final boolean repeating = periodTicks > 0L;
        final long effectivePeriod = repeating ? periodTicks : -1L;

        final int taskId = allocateTaskId();
        final BridgedBukkitTask bridged = new BridgedBukkitTask(this, taskId, plugin, false, repeating, runnableOrConsumer);
        this.tasksById.put(taskId, bridged);

        final AsyncScheduler asyncScheduler = this.asyncSchedulerSupplier.get();
        final ScheduledTask backing;
        if (repeating) {
            backing = asyncScheduler.runAtFixedRate(
                plugin,
                bridged::execute,
                clampedDelay * MILLIS_PER_TICK,
                effectivePeriod * MILLIS_PER_TICK,
                TimeUnit.MILLISECONDS
            );
        } else if (clampedDelay == 0L) {
            backing = asyncScheduler.runNow(plugin, bridged::execute);
        } else {
            backing = asyncScheduler.runDelayed(
                plugin,
                bridged::execute,
                clampedDelay * MILLIS_PER_TICK,
                TimeUnit.MILLISECONDS
            );
        }

        bridged.attachBacking(backing);
        this.registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER);
        return bridged;
    }

    public BukkitTask scheduleSync(
        final Plugin plugin,
        final Object runnableOrConsumer,
        final long delayTicks,
        final long periodTicks
    ) {
        validate(plugin, runnableOrConsumer);
        final HaybaleCompatibilityConfig config = this.configSupplier.get();

        if (!config.enabled()) {
            throw rejectUnsupported(
                plugin,
                "Legacy BukkitScheduler sync task rejected for '" + plugin.getName()
                    + "' because Haybale compatibility mode is disabled (context=" + TickThread.getThreadContext()
                    + "). Use RegionScheduler, EntityScheduler, or GlobalRegionScheduler.",
                config
            );
        }

        final HaybaleCompatibilityConfig.LegacySyncSchedulerMode mode = config.legacySyncSchedulerMode();
        final long clampedDelay = Math.max(1L, delayTicks);
        final boolean repeating = periodTicks > 0L;

        return switch (mode) {
            case REJECT -> throw rejectUnsupported(
                plugin,
                "Legacy BukkitScheduler sync task rejected for '" + plugin.getName()
                    + "' under scheduler.legacy-sync-mode=REJECT (context=" + TickThread.getThreadContext()
                    + "). Use RegionScheduler, EntityScheduler, or GlobalRegionScheduler.",
                config
            );
            case CALLER_REGION_OR_REJECT -> {
                final RegionAnchor anchor = this.currentRegionSupplier.get();
                if (anchor == null) {
                    throw rejectUnsupported(
                        plugin,
                        "Legacy BukkitScheduler sync task rejected for '" + plugin.getName()
                            + "' under CALLER_REGION_OR_REJECT: caller thread does not own a concrete region (context="
                            + TickThread.getThreadContext() + "). Cannot safely establish region ownership.",
                        config
                    );
                }
                yield scheduleOnRegion(plugin, runnableOrConsumer, anchor, clampedDelay, repeating ? periodTicks : -1L);
            }
            case CALLER_REGION_OR_EXPLICIT_GLOBAL -> {
                final RegionAnchor anchor = this.currentRegionSupplier.get();
                if (anchor != null) {
                    yield scheduleOnRegion(plugin, runnableOrConsumer, anchor, clampedDelay, repeating ? periodTicks : -1L);
                }
                if (config.isPluginApprovedGlobalSync(plugin.getName())) {
                    yield scheduleOnGlobal(plugin, runnableOrConsumer, clampedDelay, repeating ? periodTicks : -1L);
                }
                throw rejectUnsupported(
                    plugin,
                    "Legacy BukkitScheduler sync task rejected for '" + plugin.getName()
                        + "' under CALLER_REGION_OR_EXPLICIT_GLOBAL: caller thread does not own a concrete region (context="
                        + TickThread.getThreadContext()
                        + ") and plugin is not listed in compatibility.scheduler.global-sync-approved-plugins.",
                    config
                );
            }
            case CALLER_REGION_OR_GLOBAL -> {
                final RegionAnchor anchor = this.currentRegionSupplier.get();
                if (anchor != null) {
                    yield scheduleOnRegion(plugin, runnableOrConsumer, anchor, clampedDelay, repeating ? periodTicks : -1L);
                }
                yield scheduleOnGlobal(plugin, runnableOrConsumer, clampedDelay, repeating ? periodTicks : -1L);
            }
            case EXPLICIT_GLOBAL_ONLY -> {
                if (!config.isPluginApprovedGlobalSync(plugin.getName())) {
                    throw rejectUnsupported(
                        plugin,
                        "Legacy BukkitScheduler sync task rejected for '" + plugin.getName()
                            + "' under EXPLICIT_GLOBAL_ONLY: plugin is not listed in compatibility.scheduler.global-sync-approved-plugins.",
                        config
                    );
                }
                yield scheduleOnGlobal(plugin, runnableOrConsumer, clampedDelay, repeating ? periodTicks : -1L);
            }
        };
    }

    public <T> Future<T> callSyncMethod(final Plugin plugin, final Callable<T> callable) {
        Preconditions.checkArgument(plugin != null, "Plugin cannot be null");
        Preconditions.checkArgument(callable != null, "Callable cannot be null");
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        }

        final CompletableFuture<T> future = new CompletableFuture<>();
        final BukkitTask scheduled = this.scheduleSync(plugin, (Runnable) () -> {
            if (future.isCancelled()) {
                return;
            }
            try {
                future.complete(callable.call());
            } catch (final Throwable thrown) {
                future.completeExceptionally(thrown);
            }
        }, 1L, -1L);

        future.whenComplete((result, err) -> {
            if (future.isCancelled()) {
                scheduled.cancel();
            }
        });
        return future;
    }

    public void cancelTask(final int taskId) {
        if (taskId <= 0) {
            return;
        }
        final BridgedBukkitTask task = this.tasksById.remove(taskId);
        if (task != null) {
            task.cancelInternal();
        }
    }

    public void cancelTasks(final Plugin plugin) {
        Preconditions.checkArgument(plugin != null, "Cannot cancel tasks of null plugin");
        for (final BridgedBukkitTask task : this.tasksById.values()) {
            if (task.getOwner().equals(plugin)) {
                this.tasksById.remove(task.getTaskId(), task);
                task.cancelInternal();
            }
        }
    }

    public boolean isCurrentlyRunning(final int taskId) {
        final BridgedBukkitTask task = this.tasksById.get(taskId);
        return task != null && task.isRunning();
    }

    public boolean isQueued(final int taskId) {
        if (taskId <= 0) {
            return false;
        }
        final BridgedBukkitTask task = this.tasksById.get(taskId);
        return task != null && !task.isCancelled() && !task.isFinished();
    }

    public List<BukkitTask> getPendingTasks() {
        final List<BukkitTask> pending = new ArrayList<>();
        for (final BridgedBukkitTask task : this.tasksById.values()) {
            if (!task.isCancelled() && !task.isFinished()) {
                pending.add(task);
            }
        }
        return pending;
    }

    private BukkitTask scheduleOnRegion(
        final Plugin plugin,
        final Object runnableOrConsumer,
        final RegionAnchor anchor,
        final long delayTicks,
        final long periodTicks
    ) {
        final boolean repeating = periodTicks > 0L;
        final int taskId = allocateTaskId();
        final BridgedBukkitTask bridged = new BridgedBukkitTask(this, taskId, plugin, true, repeating, runnableOrConsumer);
        this.tasksById.put(taskId, bridged);

        final RegionScheduler regionScheduler = this.regionSchedulerSupplier.get();
        final ScheduledTask backing = repeating
            ? regionScheduler.runAtFixedRate(plugin, anchor.world(), anchor.chunkX(), anchor.chunkZ(), bridged::execute, delayTicks, periodTicks)
            : regionScheduler.runDelayed(plugin, anchor.world(), anchor.chunkX(), anchor.chunkZ(), bridged::execute, delayTicks);

        bridged.attachBacking(backing);
        this.registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER);
        return bridged;
    }

    private BukkitTask scheduleOnGlobal(
        final Plugin plugin,
        final Object runnableOrConsumer,
        final long delayTicks,
        final long periodTicks
    ) {
        final boolean repeating = periodTicks > 0L;
        final int taskId = allocateTaskId();
        final BridgedBukkitTask bridged = new BridgedBukkitTask(this, taskId, plugin, true, repeating, runnableOrConsumer);
        this.tasksById.put(taskId, bridged);

        final GlobalRegionScheduler globalScheduler = this.globalSchedulerSupplier.get();
        final ScheduledTask backing = repeating
            ? globalScheduler.runAtFixedRate(plugin, bridged::execute, delayTicks, periodTicks)
            : globalScheduler.runDelayed(plugin, bridged::execute, delayTicks);

        bridged.attachBacking(backing);
        this.registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER);
        return bridged;
    }

    private int allocateTaskId() {
        int id;
        do {
            id = this.nextTaskId.updateAndGet(prev -> prev == Integer.MAX_VALUE ? 1 : prev + 1);
        } while (this.tasksById.containsKey(id));
        return id;
    }

    private UnsupportedOperationException rejectUnsupported(
        final Plugin plugin,
        final String message,
        final HaybaleCompatibilityConfig config
    ) {
        this.registry.recordRuntimeFailure(
            plugin.getName(),
            HaybaleCompatibilityRegistry.FailureCategory.SCHEDULER_UNSUPPORTED,
            message,
            config
        );
        return new UnsupportedOperationException(message);
    }

    private static void validate(final Plugin plugin, final Object task) {
        Preconditions.checkArgument(plugin != null, "Plugin cannot be null");
        Preconditions.checkArgument(task instanceof Runnable || task instanceof Consumer<?>, "Task must be Runnable or Consumer");
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        }
    }

    void removeTask(final BridgedBukkitTask task) {
        this.tasksById.remove(task.getTaskId(), task);
    }

    void recordExecutionFailure(final Plugin plugin, final Throwable thrown) {
        final HaybaleCompatibilityRegistry.FailureCategory category;
        if (thrown instanceof IllegalStateException) {
            category = HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION;
        } else if (thrown instanceof UnsupportedOperationException) {
            category = HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API;
        } else {
            category = HaybaleCompatibilityRegistry.FailureCategory.OTHER;
        }
        this.registry.recordRuntimeFailure(
            plugin.getName(),
            category,
            thrown.getClass().getSimpleName() + ": " + thrown.getMessage(),
            this.configSupplier.get()
        );
    }

    private static final class BridgedBukkitTask implements BukkitTask {
        private final HaybaleLegacySchedulerBridge bridge;
        private final int taskId;
        private final Plugin plugin;
        private final boolean sync;
        private final boolean repeating;
        private final @Nullable Runnable runnable;
        private final @Nullable Consumer<BukkitTask> consumer;

        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private volatile boolean running = false;
        private volatile @Nullable ScheduledTask backing;

        @SuppressWarnings("unchecked")
        BridgedBukkitTask(
            final HaybaleLegacySchedulerBridge bridge,
            final int taskId,
            final Plugin plugin,
            final boolean sync,
            final boolean repeating,
            final Object runnableOrConsumer
        ) {
            this.bridge = bridge;
            this.taskId = taskId;
            this.plugin = plugin;
            this.sync = sync;
            this.repeating = repeating;
            if (runnableOrConsumer instanceof Runnable r) {
                this.runnable = r;
                this.consumer = null;
            } else {
                this.runnable = null;
                this.consumer = (Consumer<BukkitTask>) runnableOrConsumer;
            }
        }

        void attachBacking(final ScheduledTask backing) {
            this.backing = backing;
            if (this.cancelled.get() || !this.plugin.isEnabled()) {
                cancelInternal();
            }
        }

        void execute(final ScheduledTask scheduledTask) {
            if (this.cancelled.get() || !this.plugin.isEnabled()) {
                this.cancelled.set(true);
                scheduledTask.cancel();
                this.bridge.removeTask(this);
                return;
            }

            this.running = true;
            try {
                if (this.runnable != null) {
                    this.runnable.run();
                } else if (this.consumer != null) {
                    this.consumer.accept(this);
                }
            } catch (final Throwable thrown) {
                this.bridge.recordExecutionFailure(this.plugin, thrown);
                this.plugin.getLogger().log(
                    Level.WARNING,
                    "Legacy bridged task #" + this.taskId + " for " + this.plugin.getPluginMeta().getDisplayName()
                        + " generated an exception",
                    thrown
                );
            } finally {
                this.running = false;
                if (!this.repeating) {
                    this.finished.set(true);
                    this.bridge.removeTask(this);
                } else if (this.cancelled.get() || !this.plugin.isEnabled()) {
                    this.cancelled.set(true);
                    scheduledTask.cancel();
                    this.bridge.removeTask(this);
                }
            }
        }

        void cancelInternal() {
            this.cancelled.set(true);
            final ScheduledTask currentBacking = this.backing;
            if (currentBacking != null) {
                currentBacking.cancel();
            }
            this.bridge.removeTask(this);
        }

        boolean isRunning() {
            return this.running;
        }

        boolean isFinished() {
            return this.finished.get();
        }

        @Override
        public int getTaskId() {
            return this.taskId;
        }

        @Override
        public Plugin getOwner() {
            return this.plugin;
        }

        @Override
        public boolean isSync() {
            return this.sync;
        }

        @Override
        public boolean isCancelled() {
            if (this.cancelled.get()) {
                return true;
            }
            final ScheduledTask currentBacking = this.backing;
            return currentBacking != null && currentBacking.isCancelled();
        }

        @Override
        public void cancel() {
            this.bridge.cancelTask(this.taskId);
        }
    }
}
