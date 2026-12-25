package io.haybale.haybale.compat;

import java.io.IOException;
import java.nio.file.Path;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Central lifecycle coordinator for Haybale compatibility configuration and runtime telemetry.
 * <p>
 * Initialized during early server startup before {@code PluginInitializerManager.load(options)}.
 */
@NullMarked
public final class HaybaleCompatibilityManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("Haybale-Compat");

    private static volatile HaybaleCompatibilityConfig activeConfig = HaybaleCompatibilityConfig.defaults();
    private static volatile Path activeConfigPath = HaybaleCompatibilityConfig.DEFAULT_PATH;
    private static volatile boolean initialized = false;
    private static final HaybaleCompatibilityRegistry REGISTRY = new HaybaleCompatibilityRegistry();

    private HaybaleCompatibilityManager() {
    }

    public static synchronized HaybaleCompatibilityConfig init() {
        return init(HaybaleCompatibilityConfig.DEFAULT_PATH);
    }

    public static synchronized HaybaleCompatibilityConfig init(final Path configPath) {
        activeConfigPath = configPath;
        try {
            activeConfig = HaybaleCompatibilityConfig.loadOrCreate(configPath);
            initialized = true;
            final var dab = activeConfig.dab();
            LOGGER.info(
                "Loaded Haybale compatibility policy (enabled={}, pluginLoadingMode={}, approvedUnmarked={}, blocked={}, legacyAsyncBridge={}, legacySyncMode={}, dab={})",
                activeConfig.enabled(),
                activeConfig.pluginLoadingMode(),
                activeConfig.approvedUnmarkedPlugins().size(),
                activeConfig.blockedPlugins().size(),
                activeConfig.legacyAsyncSchedulerBridge(),
                activeConfig.legacySyncSchedulerMode(),
                dab.enabled() ? "on(" + dab.startDistance() + "/" + dab.maxTickFreq() + ")" : "off"
            );
        } catch (final IOException | IllegalArgumentException | org.yaml.snakeyaml.error.YAMLException ex) {
            LOGGER.error(
                "Failed to load Haybale compatibility config from {}. Falling back to strict safe defaults until fixed.",
                configPath.toAbsolutePath().normalize(),
                ex
            );
            activeConfig = HaybaleCompatibilityConfig.strictFallback();
            initialized = true;
        }
        return activeConfig;
    }

    public static synchronized HaybaleCompatibilityConfig reload() throws IOException {
        final HaybaleCompatibilityConfig loaded = HaybaleCompatibilityConfig.loadOrCreate(activeConfigPath);
        activeConfig = loaded;
        initialized = true;
        return loaded;
    }

    public static HaybaleCompatibilityConfig getConfig() {
        return activeConfig;
    }

    public static HaybaleCompatibilityRegistry getRegistry() {
        return REGISTRY;
    }

    public static boolean isInitialized() {
        return initialized;
    }

    /**
     * Safely bridges fire-and-forget global-only world state mutations (such as time and weather
     * setters called from player command/region threads by legacy plugins) onto the global tick
     * thread when compatibility mode is enabled and region ticking has started.
     * <p>
     * Never weakens {@code RegionizedServer#ensureGlobalTickThread}: returns {@code false} when
     * already on the global tick thread, when compatibility mode is disabled, or before region
     * ticking has started so strict thread-ownership enforcement runs untouched.
     */
    private static boolean isBridgeEnabledForCaller(
        final HaybaleCompatibilityRegistry.BridgeType type,
        final boolean globalDefault
    ) {
        final HaybaleCompatibilityConfig config = activeConfig;
        if (!config.enabled()) {
            return false;
        }
        if (!config.hasBridgePluginOverrides()) {
            return globalDefault;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        return config.isBridgeEnabledForPlugin(type, caller, globalDefault);
    }

    public static boolean canDispatchToGlobalTick() {
        return !io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread()
            && io.papermc.paper.threadedregions.TickRegions.hasStarted()
            && isBridgeEnabledForCaller(
                HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER,
                activeConfig.globalWorldTimeWeatherBridge()
            );
    }

    public static boolean tryDispatchToGlobalTick(final Runnable task) {
        return tryDispatchToGlobalTick(
            task,
            io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread(),
            io.papermc.paper.threadedregions.TickRegions.hasStarted(),
            runnable -> io.papermc.paper.threadedregions.RegionizedServer.getInstance().addTask(runnable)
        );
    }

    static boolean tryDispatchToGlobalTick(
        final Runnable task,
        final boolean isGlobalTickThread,
        final boolean tickRegionsStarted,
        final java.util.function.Consumer<Runnable> globalTaskEnqueuer
    ) {
        if (isGlobalTickThread || !tickRegionsStarted || !activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        if (!activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER,
            caller,
            activeConfig.globalWorldTimeWeatherBridge()
        )) {
            return false;
        }
        globalTaskEnqueuer.accept(task);
        REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER, caller);
        return true;
    }

    /**
     * Safely bridges fire-and-forget global-only world settings mutations (PVP, hardcore,
     * gamerules, spawn limits, and ticks per spawns) onto the global tick thread when compatibility
     * mode and {@code compatibility.bridges.global-world-settings} are enabled.
     * <p>
     * Never weakens {@code RegionizedServer#ensureGlobalTickThread}: returns {@code false} when
     * already on the global tick thread, when disabled, or before region ticking has started.
     */
    public static boolean canDispatchWorldSettingsToGlobalTick() {
        return !io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread()
            && io.papermc.paper.threadedregions.TickRegions.hasStarted()
            && isBridgeEnabledForCaller(
                HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS,
                activeConfig.globalWorldSettingsBridge()
            );
    }

    public static boolean tryDispatchWorldSettingsToGlobalTick(final Runnable task) {
        return tryDispatchWorldSettingsToGlobalTick(
            task,
            io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread(),
            io.papermc.paper.threadedregions.TickRegions.hasStarted(),
            runnable -> io.papermc.paper.threadedregions.RegionizedServer.getInstance().addTask(runnable)
        );
    }

    static boolean tryDispatchWorldSettingsToGlobalTick(
        final Runnable task,
        final boolean isGlobalTickThread,
        final boolean tickRegionsStarted,
        final java.util.function.Consumer<Runnable> globalTaskEnqueuer
    ) {
        if (isGlobalTickThread || !tickRegionsStarted || !activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        if (!activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS,
            caller,
            activeConfig.globalWorldSettingsBridge()
        )) {
            return false;
        }
        globalTaskEnqueuer.accept(task);
        REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, caller);
        return true;
    }

    /**
     * Safely queues off-global {@code Server#dispatchCommand(ConsoleCommandSender, String)} calls
     * onto the global tick thread when compatibility mode and
     * {@code compatibility.bridges.global-console-command-dispatch} are enabled.
     * <p>
     * Never weakens {@code RegionizedServer#ensureGlobalTickThread}: returns {@code false} when
     * already on the global tick thread, when disabled, or before region ticking has started.
     */
    public static boolean canDispatchConsoleCommandToGlobalTick() {
        return !io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread()
            && io.papermc.paper.threadedregions.TickRegions.hasStarted()
            && isBridgeEnabledForCaller(
                HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND,
                activeConfig.globalConsoleCommandDispatchBridge()
            );
    }

    public static boolean tryDispatchConsoleCommandToGlobalTick(final Runnable task) {
        return tryDispatchConsoleCommandToGlobalTick(
            task,
            io.papermc.paper.threadedregions.RegionizedServer.isGlobalTickThread(),
            io.papermc.paper.threadedregions.TickRegions.hasStarted(),
            runnable -> io.papermc.paper.threadedregions.RegionizedServer.getInstance().addTask(runnable)
        );
    }

    static boolean tryDispatchConsoleCommandToGlobalTick(
        final Runnable task,
        final boolean isGlobalTickThread,
        final boolean tickRegionsStarted,
        final java.util.function.Consumer<Runnable> globalTaskEnqueuer
    ) {
        if (isGlobalTickThread || !tickRegionsStarted || !activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        if (!activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND,
            caller,
            activeConfig.globalConsoleCommandDispatchBridge()
        )) {
            return false;
        }
        globalTaskEnqueuer.accept(task);
        REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND, caller);
        return true;
    }

    /**
     * Returns whether an off-region or async {@code Server#dispatchCommand(Entity, String)} /
     * {@code Player#performCommand(String)} call should be safely scheduled onto the entity's
     * owning region via Folia's {@code EntityScheduler}.
     * <p>
     * Fast-paths immediately to {@code false} when already on the entity's owning region thread.
     */
    public static boolean canDispatchEntityCommand(final net.minecraft.world.entity.Entity handle) {
        return !ca.spottedleaf.moonrise.common.util.TickThread.isTickThreadFor(handle)
            && io.papermc.paper.threadedregions.TickRegions.hasStarted()
            && isBridgeEnabledForCaller(
                HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH,
                activeConfig.entityCommandDispatchBridge()
            );
    }

    public static boolean dispatchEntityCommand(
        final org.bukkit.craftbukkit.entity.CraftEntity craftEntity,
        final java.util.function.Consumer<net.minecraft.world.entity.Entity> task
    ) {
        return tryDispatchEntityCommand(
            task,
            ca.spottedleaf.moonrise.common.util.TickThread.isTickThreadFor(craftEntity.getHandleRaw()),
            io.papermc.paper.threadedregions.TickRegions.hasStarted(),
            enqueued -> craftEntity.taskScheduler.schedule(enqueued, null, 1L)
        );
    }

    static boolean tryDispatchEntityCommand(
        final java.util.function.Consumer<net.minecraft.world.entity.Entity> task,
        final boolean isEntityTickThread,
        final boolean tickRegionsStarted,
        final java.util.function.Predicate<java.util.function.Consumer<net.minecraft.world.entity.Entity>> entityScheduler
    ) {
        if (isEntityTickThread || !tickRegionsStarted || !activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        if (!activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH,
            caller,
            activeConfig.entityCommandDispatchBridge()
        )) {
            return false;
        }
        final boolean scheduled = entityScheduler.test(task);
        if (scheduled) {
            REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH, caller);
        }
        return scheduled;
    }

    /**
     * Returns whether an off-region or async fire-and-forget void {@code Player}/{@code Entity}
     * state mutation (e.g. {@code setScoreboard}, {@code setGameMode}, {@code setAllowFlight},
     * {@code setHealth}, {@code setFoodLevel}, {@code closeInventory}, {@code saveData}) should be
     * scheduled onto the entity's owning region via Folia's {@code EntityScheduler}.
     * <p>
     * Fast-paths immediately to {@code false} when already on the entity's owning region thread.
     */
    public static boolean canDispatchEntityState(final net.minecraft.world.entity.Entity handle) {
        return !ca.spottedleaf.moonrise.common.util.TickThread.isTickThreadFor(handle)
            && io.papermc.paper.threadedregions.TickRegions.hasStarted()
            && isBridgeEnabledForCaller(
                HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE,
                activeConfig.entityStateBridge()
            );
    }

    public static boolean dispatchEntityState(
        final org.bukkit.craftbukkit.entity.CraftEntity craftEntity,
        final java.util.function.Consumer<net.minecraft.world.entity.Entity> task
    ) {
        return tryDispatchEntityState(
            task,
            ca.spottedleaf.moonrise.common.util.TickThread.isTickThreadFor(craftEntity.getHandleRaw()),
            io.papermc.paper.threadedregions.TickRegions.hasStarted(),
            enqueued -> craftEntity.taskScheduler.schedule(enqueued, null, 1L)
        );
    }

    static boolean tryDispatchEntityState(
        final java.util.function.Consumer<net.minecraft.world.entity.Entity> task,
        final boolean isEntityTickThread,
        final boolean tickRegionsStarted,
        final java.util.function.Predicate<java.util.function.Consumer<net.minecraft.world.entity.Entity>> entityScheduler
    ) {
        if (isEntityTickThread || !tickRegionsStarted || !activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        if (!activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE,
            caller,
            activeConfig.entityStateBridge()
        )) {
            return false;
        }
        final boolean scheduled = entityScheduler.test(task);
        if (scheduled) {
            REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE, caller);
        }
        return scheduled;
    }

    /**
     * Returns whether read-only {@code ServerTickManager} getters should return safe read-only
     * tick state instead of throwing {@code UnsupportedOperationException}.
     */
    public static boolean shouldBridgeReadOnlyTickManager() {
        return activeConfig.enabled();
    }

    /**
     * Normalizes a zero tick delay ({@code 0L}) to {@code 1L} ("next tick") for Folia's
     * {@code GlobalRegionScheduler}, {@code RegionScheduler}, and {@code EntityScheduler} when
     * compatibility mode is enabled, preventing {@code IllegalArgumentException} in plugins ported
     * from {@code BukkitScheduler} (such as InvSeePlusPlus). Negative delays still throw.
     */
    public static long normalizeFoliaDelayTicks(final long delayTicks) {
        return delayTicks == 0L && activeConfig.enabled() ? 1L : delayTicks;
    }

    /**
     * Returns whether legacy synchronous {@code Entity#teleport(...)} calls should be bridged
     * safely onto Folia/Canvas {@code teleportAsync(...)} without blocking the calling tick thread.
     */
    public static boolean shouldBridgeLegacyTeleport() {
        return shouldBridgeLegacyTeleport(io.papermc.paper.threadedregions.TickRegions.hasStarted());
    }

    static boolean shouldBridgeLegacyTeleport(final boolean tickRegionsStarted) {
        return tickRegionsStarted && isBridgeEnabledForCaller(
            HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC,
            activeConfig.legacyTeleportAsyncBridge()
        );
    }

    /**
     * Returns whether off-region {@code Server#getTPS()} and {@code getAverageTickTime()} calls
     * may fall back to synchronized global tick metrics instead of throwing.
     */
    public static boolean shouldFallbackOffRegionTps() {
        if (!activeConfig.enabled()) {
            return false;
        }
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        final boolean allowed = activeConfig.isBridgeEnabledForPlugin(
            HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK,
            caller,
            activeConfig.offRegionTpsFallbackBridge()
        );
        if (allowed) {
            REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK, caller);
        }
        return allowed;
    }

    /**
     * Resolves an initiated {@code teleportAsync} future for legacy synchronous {@code teleport(...)}
     * callers without ever blocking a tick thread. Returns the completed result if already finished,
     * or {@code true} once the async region transfer has been accepted.
     */
    public static boolean resolveLegacyTeleportFuture(final java.util.concurrent.CompletableFuture<Boolean> future) {
        final String caller = HaybaleFailureAttribution.findCallingPluginName().orElse(null);
        REGISTRY.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, caller);
        if (future.isDone()) {
            return Boolean.TRUE.equals(future.getNow(Boolean.FALSE));
        }
        return true;
    }

    /**
     * Emits a concise post-enable startup compatibility summary line summarizing active policy,
     * evaluated plugin classifications, and any failures recorded during startup/enable.
     */
    public static void logStartupSummary() {
        LOGGER.info(formatStartupSummary(activeConfig, REGISTRY));
        if (activeConfig.checkForUpdates()) {
            io.haybale.haybale.version.HaybaleVersionFetcher.scheduleStartupUpdateCheck(LOGGER);
        }
    }

    public static String getBStatsCompatibilityMode() {
        final HaybaleCompatibilityConfig config = activeConfig;
        return config.enabled() ? config.pluginLoadingMode().name() : "DISABLED";
    }

    public static String formatStartupSummary(
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        final long declared = registry.countByStatus(PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED);
        final long verified = registry.countByStatus(PluginCompatibilityStatus.VERIFIED_COMPATIBLE);
        final long experimental = registry.countByStatus(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED);
        final long incompatible = registry.countByStatus(PluginCompatibilityStatus.KNOWN_INCOMPATIBLE);
        final long rejected = registry.countByStatus(PluginCompatibilityStatus.REJECTED_UNMARKED);
        final long evaluated = registry.getAllRecords().size();
        final long startupFailures = registry.totalPluginFailures()
            + registry.unattributedThreadViolations()
            + registry.unattributedUnsupportedApiErrors();

        return "Startup compatibility summary: mode=" + (config.enabled() ? "ENABLED" : "DISABLED")
            + ", pluginLoading=" + config.pluginLoadingMode()
            + ", evaluated=" + evaluated
            + " (declared=" + declared
            + ", verified=" + verified
            + ", experimental=" + experimental
            + ", incompatible=" + incompatible
            + ", rejected=" + rejected + ")"
            + ", startupFailures=" + startupFailures
            + "; run '/haybale compatibility' for details.";
    }

    /**
     * Package-private test helper for deterministic unit test isolation.
     */
    static synchronized void setConfigForTesting(final HaybaleCompatibilityConfig config) {
        activeConfig = config;
        initialized = true;
    }
}
