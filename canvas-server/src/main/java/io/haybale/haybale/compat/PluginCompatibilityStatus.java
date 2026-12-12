package io.haybale.haybale.compat;

import org.jspecify.annotations.NullMarked;

/**
 * Compatibility classification for a plugin evaluated by Haybale.
 */
@NullMarked
public enum PluginCompatibilityStatus {
    /** Plugin declares {@code folia-supported: true} or {@code canvas-supported: true}. */
    DECLARED_FOLIA_SUPPORTED,
    /** Plugin does not declare Folia/Canvas support, but was explicitly approved under experimental mode. */
    EXPERIMENTAL_APPROVED,
    /** Plugin has been explicitly verified as compatible with Haybale region threading. */
    VERIFIED_COMPATIBLE,
    /** Plugin is explicitly blocked or known to be incompatible with region threading. */
    KNOWN_INCOMPATIBLE,
    /** Plugin does not declare Folia/Canvas support and was rejected by policy. */
    REJECTED_UNMARKED
}
