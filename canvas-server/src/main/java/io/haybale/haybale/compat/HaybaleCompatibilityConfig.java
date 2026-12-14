package io.haybale.haybale.compat;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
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
    boolean offRegionTpsFallbackBridge,
    boolean recordRuntimeFailures,
    int maxFailureSamplesPerPlugin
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
            # Safely dispatch off-global void World settings setters (PVP, hardcore, spawn limits, ticks per spawns) onto the global tick thread.
            global-world-settings: true
            # Safely queue off-global Bukkit#dispatchCommand(ConsoleCommandSender, ...) calls onto the global tick thread.
            global-console-command-dispatch: true
            # Allow off-region Bukkit#getTPS() and getAverageTickTime() to fall back to synchronized global tick metrics.
            off-region-tps-fallback: true

          diagnostics:
            # Record runtime thread violations and compatibility failures per plugin for /haybale diagnostics.
            record-runtime-failures: true
            # Maximum recent failure samples retained per plugin (1..200).
            max-failure-samples-per-plugin: 25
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
        if (maxFailureSamplesPerPlugin < MIN_FAILURE_SAMPLES || maxFailureSamplesPerPlugin > MAX_FAILURE_SAMPLES) {
            throw new IllegalArgumentException(
                "maxFailureSamplesPerPlugin must be between " + MIN_FAILURE_SAMPLES + " and " + MAX_FAILURE_SAMPLES
                    + ", got " + maxFailureSamplesPerPlugin
            );
        }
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
            true,
            DEFAULT_MAX_FAILURE_SAMPLES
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
        if (compatMap == null) {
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
        final boolean offRegionTpsFallbackBridge = getBoolean(
            bridgesMap,
            "off-region-tps-fallback",
            true,
            "compatibility.bridges.off-region-tps-fallback"
        );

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
            offRegionTpsFallbackBridge,
            recordFailures,
            maxSamples
        );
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
