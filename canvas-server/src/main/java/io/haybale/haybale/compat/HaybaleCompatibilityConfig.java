package io.haybale.haybale.compat;

import io.haybale.haybale.perf.HaybaleDabController;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Immutable snapshot of Haybale compatibility settings loaded from {@code config/haybale.yml}.
 * <p>
 * Intentionally independent of Minecraft {@code Bootstrap} and Canvas {@code GlobalConfiguration}
 * so it can be loaded safely before {@code PluginInitializerManager.load(options)}.
 */
@NullMarked
public record HaybaleCompatibilityConfig(
    boolean enabled,
    boolean checkForUpdates,
    PluginLoadingMode pluginLoadingMode,
    Set<String> approvedUnmarkedPlugins,
    Set<String> blockedPlugins,
    boolean warnOnExperimentalLoad,
    boolean legacyAsyncSchedulerBridge,
    LegacySyncSchedulerMode legacySyncSchedulerMode,
    Set<String> globalSyncApprovedPlugins,
    boolean legacyTeleportAsyncBridge,
    boolean globalWorldTimeWeatherBridge,
    boolean globalWorldSettingsBridge,
    boolean globalConsoleCommandDispatchBridge,
    boolean entityCommandDispatchBridge,
    boolean entityStateBridge,
    boolean offRegionTpsFallbackBridge,
    Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> bridgePluginOverrides,
    boolean recordRuntimeFailures,
    int maxFailureSamplesPerPlugin,
    HaybaleDabController.DabConfig dab
) {

    public static final Path DEFAULT_PATH = Path.of("config", "haybale.yml");
    public static final int DEFAULT_MAX_FAILURE_SAMPLES = 25;
    public static final int MIN_FAILURE_SAMPLES = 1;
    public static final int MAX_FAILURE_SAMPLES = 200;

    private static final Logger LOGGER = LoggerFactory.getLogger("Haybale-Compat");

    private static final String DEFAULT_YAML = """
        # Haybale Compatibility Configuration
        #
        # Correctness and region-threading safety take priority over plugin compatibility.
        # Haybale never disables Folia thread ownership checks or silently allows unsafe
        # cross-region access.
        compatibility:
          # Master switch for Haybale compatibility features (default: true).
          enabled: true
          # Check GitHub Releases asynchronously once after startup and log a notice if a newer build is available.
          check-for-updates: true

          plugin-loading:
            # STRICT: Only plugins declaring folia-supported or canvas-supported may load.
            # EXPERIMENTAL: Also permits unmarked plugins explicitly listed in approved-unmarked-plugins.
            # ALLOW_UNMARKED: Permits unmarked plugins to load automatically without listing them below (unless blocked).
            mode: ALLOW_UNMARKED
            # Unmarked plugins explicitly approved to load in EXPERIMENTAL mode (case-insensitive plugin names).
            # Allowing a plugin to load does NOT guarantee runtime compatibility.
            approved-unmarked-plugins: []
            # Plugins explicitly prevented from loading, even if marked folia-supported or canvas-supported.
            blocked-plugins: []
            # Log a clear warning whenever an unmarked plugin loads under EXPERIMENTAL or ALLOW_UNMARKED mode.
            warn-on-experimental-load: true

          scheduler:
            # Bridge legacy BukkitScheduler async task APIs to FoliaAsyncScheduler when compatibility.enabled is true.
            legacy-async-bridge: true
            # Policy for legacy BukkitScheduler synchronous task APIs:
            #   REJECT: Reject all legacy sync scheduling with diagnostics.
            #   CALLER_REGION_OR_REJECT: Allow only when invoked on an owning region thread; reject otherwise.
            #   CALLER_REGION_OR_EXPLICIT_GLOBAL: Use caller's owning region when on a region thread; off-region, route only global-sync-approved-plugins to GlobalRegionScheduler.
            #   CALLER_REGION_OR_GLOBAL: Use caller's owning region when on a region thread; fall back to GlobalRegionScheduler off-region without manual plugin allowlisting (default; TickThread safety remains enforced).
            #   EXPLICIT_GLOBAL_ONLY: Always route global-sync-approved-plugins to GlobalRegionScheduler.
            legacy-sync-mode: CALLER_REGION_OR_GLOBAL
            # Plugins explicitly approved for GlobalRegionScheduler routing under EXPLICIT_GLOBAL_ONLY.
            global-sync-approved-plugins: []

          bridges:
            # Safely delegate legacy synchronous Entity#teleport / Player#teleport onto Folia teleportAsync without blocking.
            legacy-teleport-async: true
            # Safely dispatch off-global void World time and weather setters onto the global tick thread.
            global-world-time-weather: true
            # Safely dispatch off-global void World settings setters (PVP, hardcore, gamerules, force-loaded chunks, world metadata, potion mixes, spawn limits, ticks per spawns) onto the global tick thread.
            global-world-settings: true
            # Safely queue off-global Bukkit#dispatchCommand(ConsoleCommandSender, ...) calls onto the global tick thread.
            global-console-command-dispatch: true
            # Safely route off-region/async Bukkit#dispatchCommand(Entity, ...) and Player#performCommand(...) calls onto Folia's EntityScheduler.
            entity-command-dispatch: true
            # Safely route off-region void Player/Entity setters (gamemode, scoreboard, flight, health, food, exp, closeInventory, saveData) onto Folia's EntityScheduler.
            entity-state-bridge: true
            # Allow off-region Bukkit#getTPS() and getAverageTickTime() to fall back to synchronized global tick metrics.
            off-region-tps-fallback: true
            # Optional per-plugin bridge overrides (case-insensitive plugin names).
            # Example:
            # plugin-overrides:
            #   SomePlugin:
            #     legacy-teleport-async: false
            plugin-overrides: {}

          diagnostics:
            # Record runtime thread violations and compatibility failures per plugin for /haybale diagnostics.
            record-runtime-failures: true
            # Maximum recent failure samples retained per plugin (1..200).
            max-failure-samples-per-plugin: 25

        performance:
          # Dynamic Activation of Brain (DAB): smoothly reduces distant idle mob AI tick frequency
          # while keeping nearby mobs, combat targets, and active villagers at full vanilla speed.
          dab:
            # Enable Dynamic Activation of Brain (default: true).
            enabled: true
            # Distance in blocks from the nearest player before AI throttling begins (default: 12).
            start-distance: 12
            # Maximum ticks between AI updates for distant mobs (default: 20 = 1 Hz floor).
            max-tick-freq: 20
            # Distance scaling exponent (higher = gentler throttling; default: 8).
            activation-dist-mod: 8
            # Entity types that always tick at full speed regardless of distance (e.g. ["villager", "iron_golem"]).
            blacklisted-entities: []
        """;

    public enum PluginLoadingMode {
        STRICT,
        EXPERIMENTAL,
        ALLOW_UNMARKED
    }

    public enum LegacySyncSchedulerMode {
        REJECT,
        CALLER_REGION_OR_REJECT,
        CALLER_REGION_OR_EXPLICIT_GLOBAL,
        CALLER_REGION_OR_GLOBAL,
        EXPLICIT_GLOBAL_ONLY
    }

    public HaybaleCompatibilityConfig {
        approvedUnmarkedPlugins = normalizeNameSet(approvedUnmarkedPlugins);
        blockedPlugins = normalizeNameSet(blockedPlugins);
        globalSyncApprovedPlugins = normalizeNameSet(globalSyncApprovedPlugins);
        bridgePluginOverrides = normalizeBridgeOverrides(bridgePluginOverrides);
        dab = dab != null ? dab : HaybaleDabController.DabConfig.defaults();
        if (maxFailureSamplesPerPlugin < MIN_FAILURE_SAMPLES || maxFailureSamplesPerPlugin > MAX_FAILURE_SAMPLES) {
            throw new IllegalArgumentException(
                "maxFailureSamplesPerPlugin must be between " + MIN_FAILURE_SAMPLES + " and " + MAX_FAILURE_SAMPLES
                    + ", got " + maxFailureSamplesPerPlugin
            );
        }
    }

    public HaybaleCompatibilityConfig(
        final boolean enabled,
        final boolean checkForUpdates,
        final PluginLoadingMode pluginLoadingMode,
        final Set<String> approvedUnmarkedPlugins,
        final Set<String> blockedPlugins,
        final boolean warnOnExperimentalLoad,
        final boolean legacyAsyncSchedulerBridge,
        final LegacySyncSchedulerMode legacySyncSchedulerMode,
        final Set<String> globalSyncApprovedPlugins,
        final boolean legacyTeleportAsyncBridge,
        final boolean globalWorldTimeWeatherBridge,
        final boolean globalWorldSettingsBridge,
        final boolean globalConsoleCommandDispatchBridge,
        final boolean entityCommandDispatchBridge,
        final boolean entityStateBridge,
        final boolean offRegionTpsFallbackBridge,
        final Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> bridgePluginOverrides,
        final boolean recordRuntimeFailures,
        final int maxFailureSamplesPerPlugin
    ) {
        this(
            enabled,
            checkForUpdates,
            pluginLoadingMode,
            approvedUnmarkedPlugins,
            blockedPlugins,
            warnOnExperimentalLoad,
            legacyAsyncSchedulerBridge,
            legacySyncSchedulerMode,
            globalSyncApprovedPlugins,
            legacyTeleportAsyncBridge,
            globalWorldTimeWeatherBridge,
            globalWorldSettingsBridge,
            globalConsoleCommandDispatchBridge,
            entityCommandDispatchBridge,
            entityStateBridge,
            offRegionTpsFallbackBridge,
            bridgePluginOverrides,
            recordRuntimeFailures,
            maxFailureSamplesPerPlugin,
            HaybaleDabController.DabConfig.defaults()
        );
    }

    public HaybaleCompatibilityConfig(
        final boolean enabled,
        final boolean checkForUpdates,
        final PluginLoadingMode pluginLoadingMode,
        final Set<String> approvedUnmarkedPlugins,
        final Set<String> blockedPlugins,
        final boolean warnOnExperimentalLoad,
        final boolean legacyAsyncSchedulerBridge,
        final LegacySyncSchedulerMode legacySyncSchedulerMode,
        final Set<String> globalSyncApprovedPlugins,
        final boolean legacyTeleportAsyncBridge,
        final boolean globalWorldTimeWeatherBridge,
        final boolean globalWorldSettingsBridge,
        final boolean globalConsoleCommandDispatchBridge,
        final boolean offRegionTpsFallbackBridge,
        final Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> bridgePluginOverrides,
        final boolean recordRuntimeFailures,
        final int maxFailureSamplesPerPlugin
    ) {
        this(
            enabled,
            checkForUpdates,
            pluginLoadingMode,
            approvedUnmarkedPlugins,
            blockedPlugins,
            warnOnExperimentalLoad,
            legacyAsyncSchedulerBridge,
            legacySyncSchedulerMode,
            globalSyncApprovedPlugins,
            legacyTeleportAsyncBridge,
            globalWorldTimeWeatherBridge,
            globalWorldSettingsBridge,
            globalConsoleCommandDispatchBridge,
            globalConsoleCommandDispatchBridge,
            globalConsoleCommandDispatchBridge,
            offRegionTpsFallbackBridge,
            bridgePluginOverrides,
            recordRuntimeFailures,
            maxFailureSamplesPerPlugin,
            HaybaleDabController.DabConfig.defaults()
        );
    }

    public HaybaleCompatibilityConfig(
        final boolean enabled,
        final boolean checkForUpdates,
        final PluginLoadingMode pluginLoadingMode,
        final Set<String> approvedUnmarkedPlugins,
        final Set<String> blockedPlugins,
        final boolean warnOnExperimentalLoad,
        final boolean legacyAsyncSchedulerBridge,
        final LegacySyncSchedulerMode legacySyncSchedulerMode,
        final Set<String> globalSyncApprovedPlugins,
        final boolean legacyTeleportAsyncBridge,
        final boolean globalWorldTimeWeatherBridge,
        final boolean globalWorldSettingsBridge,
        final boolean globalConsoleCommandDispatchBridge,
        final boolean offRegionTpsFallbackBridge,
        final boolean recordRuntimeFailures,
        final int maxFailureSamplesPerPlugin
    ) {
        this(
            enabled,
            checkForUpdates,
            pluginLoadingMode,
            approvedUnmarkedPlugins,
            blockedPlugins,
            warnOnExperimentalLoad,
            legacyAsyncSchedulerBridge,
            legacySyncSchedulerMode,
            globalSyncApprovedPlugins,
            legacyTeleportAsyncBridge,
            globalWorldTimeWeatherBridge,
            globalWorldSettingsBridge,
            globalConsoleCommandDispatchBridge,
            globalConsoleCommandDispatchBridge,
            globalConsoleCommandDispatchBridge,
            offRegionTpsFallbackBridge,
            Map.of(),
            recordRuntimeFailures,
            maxFailureSamplesPerPlugin
        );
    }

    public HaybaleCompatibilityConfig(
        final boolean enabled,
        final PluginLoadingMode pluginLoadingMode,
        final Set<String> approvedUnmarkedPlugins,
        final Set<String> blockedPlugins,
        final boolean warnOnExperimentalLoad,
        final boolean legacyAsyncSchedulerBridge,
        final LegacySyncSchedulerMode legacySyncSchedulerMode,
        final Set<String> globalSyncApprovedPlugins,
        final boolean legacyTeleportAsyncBridge,
        final boolean globalWorldTimeWeatherBridge,
        final boolean offRegionTpsFallbackBridge,
        final boolean recordRuntimeFailures,
        final int maxFailureSamplesPerPlugin
    ) {
        this(
            enabled,
            true,
            pluginLoadingMode,
            approvedUnmarkedPlugins,
            blockedPlugins,
            warnOnExperimentalLoad,
            legacyAsyncSchedulerBridge,
            legacySyncSchedulerMode,
            globalSyncApprovedPlugins,
            legacyTeleportAsyncBridge,
            globalWorldTimeWeatherBridge,
            globalWorldTimeWeatherBridge,
            globalWorldTimeWeatherBridge,
            offRegionTpsFallbackBridge,
            recordRuntimeFailures,
            maxFailureSamplesPerPlugin
        );
    }

    public HaybaleCompatibilityConfig(
        final boolean enabled,
        final PluginLoadingMode pluginLoadingMode,
        final Set<String> approvedUnmarkedPlugins,
        final Set<String> blockedPlugins,
        final boolean warnOnExperimentalLoad,
        final boolean legacyAsyncSchedulerBridge,
        final LegacySyncSchedulerMode legacySyncSchedulerMode,
        final Set<String> globalSyncApprovedPlugins,
        final boolean recordRuntimeFailures,
        final int maxFailureSamplesPerPlugin
    ) {
        this(
            enabled,
            true,
            pluginLoadingMode,
            approvedUnmarkedPlugins,
            blockedPlugins,
            warnOnExperimentalLoad,
            legacyAsyncSchedulerBridge,
            legacySyncSchedulerMode,
            globalSyncApprovedPlugins,
            enabled,
            enabled,
            enabled,
            enabled,
            enabled,
            recordRuntimeFailures,
            maxFailureSamplesPerPlugin
        );
    }

    public static HaybaleCompatibilityConfig defaults() {
        return new HaybaleCompatibilityConfig(
            true,
            true,
            PluginLoadingMode.ALLOW_UNMARKED,
            Set.of(),
            Set.of(),
            true,
            true,
            LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL,
            Set.of(),
            true,
            true,
            true,
            true,
            true,
            true,
            DEFAULT_MAX_FAILURE_SAMPLES
        );
    }

    /**
     * Conservative strict configuration used when {@code config/haybale.yml} cannot be parsed,
     * ensuring malformed files never silently bypass {@code blocked-plugins} or safety rules.
     */
    public static HaybaleCompatibilityConfig strictFallback() {
        return new HaybaleCompatibilityConfig(
            false,
            false,
            PluginLoadingMode.STRICT,
            Set.of(),
            Set.of(),
            true,
            false,
            LegacySyncSchedulerMode.REJECT,
            Set.of(),
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            Map.of(),
            true,
            DEFAULT_MAX_FAILURE_SAMPLES,
            HaybaleDabController.DabConfig.disabled()
        );
    }

    public static String normalizePluginName(final String pluginName) {
        return pluginName.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isPluginBlocked(final String pluginName) {
        return this.blockedPlugins.contains(normalizePluginName(pluginName));
    }

    public boolean isPluginApprovedUnmarked(final String pluginName) {
        return this.approvedUnmarkedPlugins.contains(normalizePluginName(pluginName));
    }

    public boolean isPluginApprovedGlobalSync(final String pluginName) {
        return this.globalSyncApprovedPlugins.contains(normalizePluginName(pluginName));
    }

    public boolean hasBridgePluginOverrides() {
        return !this.bridgePluginOverrides.isEmpty();
    }

    public boolean isBridgeEnabledForPlugin(
        final HaybaleCompatibilityRegistry.BridgeType type,
        final @Nullable String pluginName,
        final boolean defaultEnabled
    ) {
        if (pluginName == null || pluginName.isBlank() || this.bridgePluginOverrides.isEmpty()) {
            return defaultEnabled;
        }
        final Map<HaybaleCompatibilityRegistry.BridgeType, Boolean> overrides =
            this.bridgePluginOverrides.get(normalizePluginName(pluginName));
        if (overrides == null) {
            return defaultEnabled;
        }
        final Boolean override = overrides.get(type);
        return override != null ? override : defaultEnabled;
    }

    /**
     * Loads compatibility configuration from {@code configPath}. If the file does not exist,
     * writes the default template and returns {@link #defaults()}.
     *
     * @throws IllegalArgumentException if required enum or bounded numeric settings are invalid
     * @throws IOException if reading or writing the file fails
     */
    public static HaybaleCompatibilityConfig loadOrCreate(final Path configPath) throws IOException {
        final Path normalized = configPath.toAbsolutePath().normalize();
        if (Files.notExists(normalized)) {
            final Path parent = normalized.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(normalized, DEFAULT_YAML, StandardCharsets.UTF_8);
            LOGGER.info("Created default Haybale compatibility configuration at {}", normalized);
            return defaults();
        }
        return load(normalized);
    }

    public static HaybaleCompatibilityConfig load(final Path configPath) throws IOException {
        final LoaderOptions loaderOptions = new LoaderOptions();
        final Yaml yaml = new Yaml(new SafeConstructor(loaderOptions));
        final Object rawRoot;
        try (final Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
            rawRoot = yaml.load(reader);
        }

        if (rawRoot == null) {
            return defaults();
        }
        if (!(rawRoot instanceof Map<?, ?> rootMap)) {
            throw new IllegalArgumentException("Invalid config/haybale.yml: top-level YAML document must be a mapping");
        }

        final Map<?, ?> compatMap = getOptionalMap(rootMap, "compatibility");
        final Map<?, ?> performanceMap = getOptionalMap(rootMap, "performance");
        if (compatMap == null && performanceMap == null) {
            return defaults();
        }

        final boolean enabled = getBoolean(compatMap, "enabled", true, "compatibility.enabled");
        final boolean checkForUpdates = getBoolean(compatMap, "check-for-updates", true, "compatibility.check-for-updates");

        final Map<?, ?> pluginLoadingMap = getOptionalMap(compatMap, "plugin-loading");
        final PluginLoadingMode loadingMode = getEnum(
            pluginLoadingMap,
            "mode",
            PluginLoadingMode.class,
            PluginLoadingMode.ALLOW_UNMARKED,
            "compatibility.plugin-loading.mode"
        );
        final Set<String> approvedUnmarked = getStringSet(
            pluginLoadingMap,
            "approved-unmarked-plugins",
            "compatibility.plugin-loading.approved-unmarked-plugins"
        );
        final Set<String> blocked = getStringSet(
            pluginLoadingMap,
            "blocked-plugins",
            "compatibility.plugin-loading.blocked-plugins"
        );
        final boolean warnExperimental = getBoolean(
            pluginLoadingMap,
            "warn-on-experimental-load",
            true,
            "compatibility.plugin-loading.warn-on-experimental-load"
        );

        final Map<?, ?> schedulerMap = getOptionalMap(compatMap, "scheduler");
        final boolean legacyAsyncBridge = getBoolean(
            schedulerMap,
            "legacy-async-bridge",
            true,
            "compatibility.scheduler.legacy-async-bridge"
        );
        final LegacySyncSchedulerMode legacySyncMode = getEnum(
            schedulerMap,
            "legacy-sync-mode",
            LegacySyncSchedulerMode.class,
            LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL,
            "compatibility.scheduler.legacy-sync-mode"
        );
        final Set<String> globalSyncApproved = getStringSet(
            schedulerMap,
            "global-sync-approved-plugins",
            "compatibility.scheduler.global-sync-approved-plugins"
        );

        final Map<?, ?> bridgesMap = getOptionalMap(compatMap, "bridges");
        final boolean legacyTeleportAsyncBridge = getBoolean(
            bridgesMap,
            "legacy-teleport-async",
            true,
            "compatibility.bridges.legacy-teleport-async"
        );
        final boolean globalWorldTimeWeatherBridge = getBoolean(
            bridgesMap,
            "global-world-time-weather",
            true,
            "compatibility.bridges.global-world-time-weather"
        );
        final boolean globalWorldSettingsBridge = getBoolean(
            bridgesMap,
            "global-world-settings",
            true,
            "compatibility.bridges.global-world-settings"
        );
        final boolean globalConsoleCommandDispatchBridge = getBoolean(
            bridgesMap,
            "global-console-command-dispatch",
            true,
            "compatibility.bridges.global-console-command-dispatch"
        );
        final boolean entityCommandDispatchBridge = getBoolean(
            bridgesMap,
            "entity-command-dispatch",
            true,
            "compatibility.bridges.entity-command-dispatch"
        );
        final boolean entityStateBridge = getBoolean(
            bridgesMap,
            "entity-state-bridge",
            true,
            "compatibility.bridges.entity-state-bridge"
        );
        final boolean offRegionTpsFallbackBridge = getBoolean(
            bridgesMap,
            "off-region-tps-fallback",
            true,
            "compatibility.bridges.off-region-tps-fallback"
        );
        final Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> bridgePluginOverrides =
            getBridgePluginOverrides(bridgesMap);

        final Map<?, ?> diagnosticsMap = getOptionalMap(compatMap, "diagnostics");
        final boolean recordFailures = getBoolean(
            diagnosticsMap,
            "record-runtime-failures",
            true,
            "compatibility.diagnostics.record-runtime-failures"
        );
        final int maxSamples = getInt(
            diagnosticsMap,
            "max-failure-samples-per-plugin",
            DEFAULT_MAX_FAILURE_SAMPLES,
            "compatibility.diagnostics.max-failure-samples-per-plugin"
        );

        final Map<?, ?> dabMap = getOptionalMap(performanceMap, "dab");
        final HaybaleDabController.DabConfig dabConfig = new HaybaleDabController.DabConfig(
            getBoolean(dabMap, "enabled", true, "performance.dab.enabled"),
            getInt(dabMap, "start-distance", HaybaleDabController.DEFAULT_START_DISTANCE, "performance.dab.start-distance"),
            getInt(dabMap, "max-tick-freq", HaybaleDabController.DEFAULT_MAX_TICK_FREQ, "performance.dab.max-tick-freq"),
            getInt(dabMap, "activation-dist-mod", HaybaleDabController.DEFAULT_ACTIVATION_DIST_MOD, "performance.dab.activation-dist-mod"),
            getStringSet(dabMap, "blacklisted-entities", "performance.dab.blacklisted-entities")
        );

        return new HaybaleCompatibilityConfig(
            enabled,
            checkForUpdates,
            loadingMode,
            approvedUnmarked,
            blocked,
            warnExperimental,
            legacyAsyncBridge,
            legacySyncMode,
            globalSyncApproved,
            legacyTeleportAsyncBridge,
            globalWorldTimeWeatherBridge,
            globalWorldSettingsBridge,
            globalConsoleCommandDispatchBridge,
            entityCommandDispatchBridge,
            entityStateBridge,
            offRegionTpsFallbackBridge,
            bridgePluginOverrides,
            recordFailures,
            maxSamples,
            dabConfig
        );
    }

    private static Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> normalizeBridgeOverrides(
        final @Nullable Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> input
    ) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        final Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> out = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> entry : input.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            final String plugin = normalizePluginName(entry.getKey());
            if (plugin.isEmpty()) {
                continue;
            }
            final EnumMap<HaybaleCompatibilityRegistry.BridgeType, Boolean> inner =
                new EnumMap<>(HaybaleCompatibilityRegistry.BridgeType.class);
            inner.putAll(entry.getValue());
            out.put(plugin, Collections.unmodifiableMap(inner));
        }
        return out.isEmpty() ? Map.of() : Collections.unmodifiableMap(out);
    }

    private static Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> getBridgePluginOverrides(
        final @Nullable Map<?, ?> bridgesMap
    ) {
        final Map<?, ?> rawOverrides = getOptionalMap(bridgesMap, "plugin-overrides");
        if (rawOverrides == null || rawOverrides.isEmpty()) {
            return Map.of();
        }
        final Map<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> out = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawOverrides.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            if (!(entry.getKey() instanceof String rawPlugin)) {
                throw new IllegalArgumentException(
                    "Expected plugin name string under 'compatibility.bridges.plugin-overrides', got "
                        + entry.getKey().getClass().getSimpleName()
                );
            }
            if (!(entry.getValue() instanceof Map<?, ?> bridgeMap)) {
                throw new IllegalArgumentException(
                    "Expected YAML mapping at 'compatibility.bridges.plugin-overrides." + rawPlugin + "', got "
                        + entry.getValue().getClass().getSimpleName()
                );
            }
            final EnumMap<HaybaleCompatibilityRegistry.BridgeType, Boolean> parsed =
                new EnumMap<>(HaybaleCompatibilityRegistry.BridgeType.class);
            for (final Map.Entry<?, ?> bridgeEntry : bridgeMap.entrySet()) {
                if (bridgeEntry.getKey() == null || bridgeEntry.getValue() == null) {
                    continue;
                }
                final String key = String.valueOf(bridgeEntry.getKey()).trim().toLowerCase(Locale.ROOT);
                final HaybaleCompatibilityRegistry.BridgeType type = parseBridgeKey(key, rawPlugin);
                if (!(bridgeEntry.getValue() instanceof Boolean bool)) {
                    throw new IllegalArgumentException(
                        "Invalid boolean at 'compatibility.bridges.plugin-overrides." + rawPlugin + "." + key + "': "
                            + bridgeEntry.getValue()
                    );
                }
                parsed.put(type, bool);
            }
            if (!parsed.isEmpty()) {
                out.put(normalizePluginName(rawPlugin), Collections.unmodifiableMap(parsed));
            }
        }
        return out.isEmpty() ? Map.of() : Collections.unmodifiableMap(out);
    }

    private static HaybaleCompatibilityRegistry.BridgeType parseBridgeKey(final String key, final String plugin) {
        return switch (key) {
            case "legacy-teleport-async" -> HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC;
            case "global-world-time-weather" -> HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER;
            case "global-world-settings" -> HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS;
            case "global-console-command-dispatch" -> HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND;
            case "entity-command-dispatch" -> HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH;
            case "entity-state-bridge" -> HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE;
            case "off-region-tps-fallback" -> HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK;
            default -> throw new IllegalArgumentException(
                "Unknown bridge key '" + key + "' at 'compatibility.bridges.plugin-overrides." + plugin
                    + "'. Allowed keys: [legacy-teleport-async, global-world-time-weather, global-world-settings, global-console-command-dispatch, entity-command-dispatch, entity-state-bridge, off-region-tps-fallback]"
            );
        };
    }

    private static Set<String> normalizeNameSet(final Collection<String> input) {
        if (input.isEmpty()) {
            return Set.of();
        }
        final Set<String> normalized = new LinkedHashSet<>(input.size());
        for (final String raw : input) {
            final String trimmed = normalizePluginName(raw);
            if (!trimmed.isEmpty()) {
                normalized.add(trimmed);
            }
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static @Nullable Map<?, ?> getOptionalMap(final @Nullable Map<?, ?> parent, final String key) {
        if (parent == null || !parent.containsKey(key)) {
            return null;
        }
        final Object value = parent.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected YAML mapping at key '" + key + "', got " + value.getClass().getSimpleName());
        }
        return map;
    }

    private static boolean getBoolean(
        final @Nullable Map<?, ?> map,
        final String key,
        final boolean defaultValue,
        final String fullPath
    ) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) {
            return defaultValue;
        }
        final Object value = map.get(key);
        if (value instanceof Boolean bool) {
            return bool;
        }
        throw new IllegalArgumentException("Invalid boolean at '" + fullPath + "': " + value);
    }

    private static int getInt(
        final @Nullable Map<?, ?> map,
        final String key,
        final int defaultValue,
        final String fullPath
    ) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) {
            return defaultValue;
        }
        final Object value = map.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalArgumentException("Invalid integer at '" + fullPath + "': " + value);
    }

    private static <E extends Enum<E>> E getEnum(
        final @Nullable Map<?, ?> map,
        final String key,
        final Class<E> enumClass,
        final E defaultValue,
        final String fullPath
    ) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) {
            return defaultValue;
        }
        final Object value = map.get(key);
        if (!(value instanceof String str)) {
            throw new IllegalArgumentException("Invalid string enum at '" + fullPath + "': " + value);
        }
        final String normalized = str.trim().toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(enumClass, normalized);
        } catch (final IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                "Invalid value '" + str + "' at '" + fullPath + "'. Allowed values: " + java.util.Arrays.toString(enumClass.getEnumConstants()),
                ex
            );
        }
    }

    private static Set<String> getStringSet(
        final @Nullable Map<?, ?> map,
        final String key,
        final String fullPath
    ) {
        if (map == null || !map.containsKey(key) || map.get(key) == null) {
            return Set.of();
        }
        final Object value = map.get(key);
        if (!(value instanceof Collection<?> collection)) {
            throw new IllegalArgumentException("Expected YAML list at '" + fullPath + "', got " + value.getClass().getSimpleName());
        }
        final Set<String> out = new LinkedHashSet<>(collection.size());
        for (final Object element : collection) {
            if (element == null) {
                continue;
            }
            if (!(element instanceof String str)) {
                throw new IllegalArgumentException("Expected string entry in '" + fullPath + "', got " + element.getClass().getSimpleName());
            }
            final String normalized = normalizePluginName(str);
            if (!normalized.isEmpty()) {
                out.add(normalized);
            }
        }
        return Collections.unmodifiableSet(out);
    }
}
