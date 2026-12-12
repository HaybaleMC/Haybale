package io.haybale.haybale.compat;

import io.papermc.paper.plugin.configuration.PluginMeta;
import java.util.Objects;
import org.jspecify.annotations.NullMarked;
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

    private HaybalePluginLoadGate() {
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

        return decision;
    }
}
