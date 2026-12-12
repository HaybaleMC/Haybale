package io.haybale.haybale.compat;

import io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader;
import java.util.Optional;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Non-invasive error-path telemetry helper that attributes runtime thread violations and event
 * exceptions back to their originating plugin without weakening any safety checks or adding
 * overhead to the normal execution path.
 */
@NullMarked
public final class HaybaleFailureAttribution {

    private static final StackWalker STACK_WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private HaybaleFailureAttribution() {
    }

    /**
     * Invoked strictly on the failure path of {@code TickThread.ensureTickThread(...)} immediately
     * before throwing {@link IllegalStateException}. Never suppresses or alters the exception.
     */
    public static void recordThreadViolation(final @Nullable String message) {
        try {
            final HaybaleCompatibilityConfig config = HaybaleCompatibilityManager.getConfig();
            if (!config.recordRuntimeFailures()) {
                return;
            }
            final HaybaleCompatibilityRegistry registry = HaybaleCompatibilityManager.getRegistry();
            final Optional<String> pluginName = findCallingPluginName();
            if (pluginName.isPresent()) {
                registry.recordRuntimeFailure(
                    pluginName.get(),
                    HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION,
                    message,
                    config
                );
            } else {
                registry.recordUnattributedThreadViolation(config);
            }
        } catch (final Throwable ignored) {
            // Telemetry must never mask or alter the underlying thread violation exception.
        }
    }

    /**
     * Invoked strictly on the failure path of Folia/Canvas {@link UnsupportedOperationException}
     * APIs immediately before throwing. Never suppresses or alters the exception and adds zero
     * overhead to supported execution paths.
     */
    public static void recordUnsupportedApi(final String apiName, final @Nullable String reason) {
        try {
            final HaybaleCompatibilityConfig config = HaybaleCompatibilityManager.getConfig();
            if (!config.recordRuntimeFailures()) {
                return;
            }
            final HaybaleCompatibilityRegistry registry = HaybaleCompatibilityManager.getRegistry();
            final Optional<String> pluginName = findCallingPluginName();
            if (pluginName.isPresent()) {
                final String detail = reason != null && !reason.isBlank()
                    ? apiName + ": " + reason
                    : apiName;
                registry.recordRuntimeFailure(
                    pluginName.get(),
                    HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API,
                    detail,
                    config
                );
            } else {
                registry.recordUnattributedUnsupportedApi(config);
            }
        } catch (final Throwable ignored) {
            // Telemetry must never mask or alter the underlying UnsupportedOperationException.
        }
    }

    public static void recordEventFailure(final Plugin plugin, final String eventName, final Throwable thrown) {
        try {
            final HaybaleCompatibilityConfig config = HaybaleCompatibilityManager.getConfig();
            if (!config.recordRuntimeFailures()) {
                return;
            }
            final HaybaleCompatibilityRegistry.FailureCategory category = classifyThrowable(thrown);
            final String detail = eventName + " -> " + thrown.getClass().getSimpleName()
                + (thrown.getMessage() != null ? ": " + thrown.getMessage() : "");
            HaybaleCompatibilityManager.getRegistry().recordRuntimeFailure(plugin.getName(), category, detail, config);
        } catch (final Throwable ignored) {
            // Telemetry must never disrupt PaperEventManager error handling.
        }
    }

    static HaybaleCompatibilityRegistry.FailureCategory classifyThrowable(final Throwable thrown) {
        Throwable cursor = thrown;
        int depth = 0;
        while (cursor != null && depth < 8) {
            if (cursor instanceof IllegalStateException) {
                return HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION;
            }
            if (cursor instanceof UnsupportedOperationException) {
                return HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return HaybaleCompatibilityRegistry.FailureCategory.EVENT_FAILURE;
    }

    private static Optional<String> findCallingPluginName() {
        return STACK_WALKER.walk(frames -> frames
            .map(StackWalker.StackFrame::getDeclaringClass)
            .map(Class::getClassLoader)
            .filter(ConfiguredPluginClassLoader.class::isInstance)
            .map(ConfiguredPluginClassLoader.class::cast)
            .map(loader -> loader.getConfiguration().getName())
            .findFirst());
    }
}
