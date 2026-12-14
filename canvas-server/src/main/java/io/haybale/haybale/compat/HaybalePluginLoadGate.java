package io.haybale.haybale.compat;

import io.papermc.paper.plugin.configuration.PluginMeta;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Enforces Haybale's plugin loading compatibility policy at plugin provider creation time
 * (both Paper and Spigot plugins, during server boot and runtime loading).
 * <p>
 * Does not mutate {@link PluginMeta#isFoliaSupported()}.
 */
@NullMarked
public final class HaybalePluginLoadGate {

    private static final Logger LOGGER = LoggerFactory.getLogger("Haybale-Compat");
    private static final String COMPAT_DOCS_URL = "https://haybalemc.github.io/docs/compatibility/plugins";
    private static final Map<String, String> KNOWN_INCOMPATIBILITY_ADVISORIES = Map.of(
        "multiverse-core",
        "Multiverse-Core hits cross-region BlockSafety and off-global world creation errors on region-threaded servers. "
            + "Consider using Worlds (by TheNextLvl) or adding Multiverse-Core to blocked-plugins in config/haybale.yml. See "
            + COMPAT_DOCS_URL,
        "fastasyncworldedit",
        "Paper builds of FastAsyncWorldEdit access removed single-threaded NMS fields (MinecraftServer.currentTick). "
            + "Use a Folia-compatible WorldEdit/FAWE build or add it to blocked-plugins in config/haybale.yml. See "
            + COMPAT_DOCS_URL
    );

    private HaybalePluginLoadGate() {
    }

    public static @Nullable String getKnownIncompatibilityAdvisory(
        final String pluginName,
        final boolean declaredFoliaSupported
    ) {
        if (declaredFoliaSupported) {
            return null;
        }
        return KNOWN_INCOMPATIBILITY_ADVISORIES.get(HaybaleCompatibilityConfig.normalizePluginName(pluginName));
    }

    public static PluginCompatibilityDecision evaluate(final PluginMeta meta) {
        return evaluate(meta, HaybaleCompatibilityManager.getConfig());
    }

    public static PluginCompatibilityDecision evaluate(
        final PluginMeta meta,
        final HaybaleCompatibilityConfig config
    ) {
        Objects.requireNonNull(meta, "meta");
        Objects.requireNonNull(config, "config");

        PluginCompatibilityDecision decision = HaybalePluginCompatibilityPolicy.evaluate(
            meta.getName(),
            meta.getDisplayName(),
            meta.isFoliaSupported(),
            config
        );

        // Prevent bypassing blocked-plugins via provides aliases
        if (decision.allowed()) {
            for (final String provided : meta.getProvidedPlugins()) {
                if (config.isPluginBlocked(provided)) {
                    decision = new PluginCompatibilityDecision(
                        false,
                        PluginCompatibilityStatus.KNOWN_INCOMPATIBLE,
                        "Plugin '" + meta.getDisplayName() + "' provides blocked plugin identifier '" + provided
                            + "' listed in config/haybale.yml (compatibility.plugin-loading.blocked-plugins).",
                        false
                    );
                    break;
                }
            }
        }

        return decision;
    }

    public static PluginCompatibilityDecision checkAndRecord(final PluginMeta meta) {
        return checkAndRecord(meta, HaybaleCompatibilityManager.getConfig(), HaybaleCompatibilityManager.getRegistry());
    }

    public static PluginCompatibilityDecision checkAndRecord(
        final PluginMeta meta,
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        Objects.requireNonNull(meta, "meta");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(registry, "registry");

        final PluginCompatibilityDecision decision = evaluate(meta, config);

        registry.recordEvaluation(
            meta.getName(),
            meta.getDisplayName(),
            meta.getVersion(),
            meta.isFoliaSupported(),
            decision
        );

        if (!decision.allowed()) {
            throw new RuntimeException(decision.reason());
        }

        if (decision.warnOnLoad()) {
            LOGGER.warn(
                "{} PluginMeta#isFoliaSupported() remains false.",
                decision.reason()
            );
        }

        final @Nullable String advisory = getKnownIncompatibilityAdvisory(meta.getName(), meta.isFoliaSupported());
        if (advisory != null) {
            LOGGER.warn("Known compatibility advisory for '{}': {}", meta.getDisplayName(), advisory);
        }

        return decision;
    }
}
