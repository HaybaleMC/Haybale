package io.haybale.haybale.compat;

import org.jspecify.annotations.NullMarked;

/**
 * Immutable outcome of evaluating whether a plugin is permitted to load under Haybale's compatibility policy.
 */
@NullMarked
public record PluginCompatibilityDecision(
    boolean allowed,
    PluginCompatibilityStatus status,
    String reason,
    boolean warnOnLoad
) {
}
