package io.haybale.haybale.compat;

import java.util.Objects;
import org.jspecify.annotations.NullMarked;

/**
 * Deterministic policy evaluator for plugin loading under Haybale.
 * <p>
 * Preserves plugin metadata honesty: evaluating or approving a plugin here never mutates
 * {@code PluginMeta#isFoliaSupported()}.
 */
@NullMarked
public final class HaybalePluginCompatibilityPolicy {

    private HaybalePluginCompatibilityPolicy() {
    }

    public static PluginCompatibilityDecision evaluate(
        final String pluginName,
        final String displayName,
        final boolean declaredFoliaSupported,
        final HaybaleCompatibilityConfig config
    ) {
        Objects.requireNonNull(pluginName, "pluginName");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(config, "config");

        if (config.isPluginBlocked(pluginName)) {
            return new PluginCompatibilityDecision(
                false,
                PluginCompatibilityStatus.KNOWN_INCOMPATIBLE,
                "Plugin '" + displayName + "' is explicitly blocked by config/haybale.yml (compatibility.plugin-loading.blocked-plugins).",
                false
            );
        }

        if (declaredFoliaSupported) {
            return new PluginCompatibilityDecision(
                true,
                PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED,
                "Plugin declares Folia or Canvas region-threading support.",
                false
            );
        }

        if (!config.enabled()) {
            return new PluginCompatibilityDecision(
                false,
                PluginCompatibilityStatus.REJECTED_UNMARKED,
                "Could not load plugin '" + displayName + "' as it is not marked as supporting Folia (Haybale compatibility mode is disabled).",
                false
            );
        }

        if (config.pluginLoadingMode() == HaybaleCompatibilityConfig.PluginLoadingMode.STRICT) {
            return new PluginCompatibilityDecision(
                false,
                PluginCompatibilityStatus.REJECTED_UNMARKED,
                "Could not load plugin '" + displayName + "' as it is not marked as supporting Folia (plugin-loading.mode is STRICT).",
                false
            );
        }

        if (config.pluginLoadingMode() == HaybaleCompatibilityConfig.PluginLoadingMode.ALLOW_UNMARKED) {
            return new PluginCompatibilityDecision(
                true,
                PluginCompatibilityStatus.EXPERIMENTAL_APPROVED,
                "Loaded unmarked plugin '" + displayName + "' under Haybale ALLOW_UNMARKED mode (config/haybale.yml). Loading does not guarantee region-threading compatibility.",
                config.warnOnExperimentalLoad()
            );
        }

        if (config.isPluginApprovedUnmarked(pluginName)) {
            return new PluginCompatibilityDecision(
                true,
                PluginCompatibilityStatus.EXPERIMENTAL_APPROVED,
                "Loaded unmarked plugin '" + displayName + "' via explicit approval in config/haybale.yml (EXPERIMENTAL mode). Loading does not guarantee region-threading compatibility.",
                config.warnOnExperimentalLoad()
            );
        }

        return new PluginCompatibilityDecision(
            false,
            PluginCompatibilityStatus.REJECTED_UNMARKED,
            "Could not load plugin '" + displayName + "' as it is not marked as supporting Folia and is not listed in compatibility.plugin-loading.approved-unmarked-plugins.",
            false
        );
    }
}
