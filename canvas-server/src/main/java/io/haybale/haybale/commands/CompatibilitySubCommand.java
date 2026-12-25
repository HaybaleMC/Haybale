package io.haybale.haybale.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.haybale.haybale.compat.PluginCompatibilityStatus;
import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import org.jspecify.annotations.NullMarked;

/**
 * Implements:
 * <ul>
 *   <li>{@code /haybale compatibility}</li>
 *   <li>{@code /haybale compatibility plugins}</li>
 *   <li>{@code /haybale compatibility failures}</li>
 *   <li>{@code /haybale compatibility inspect <plugin>}</li>
 *   <li>{@code /haybale compatibility reload}</li>
 *   <li>{@code /haybale compatibility clear}</li>
 * </ul>
 */
@NullMarked
public final class CompatibilitySubCommand implements HaybaleSubCommand {

    private static final TextColor HEADER = TextColor.color(0xFACC15);
    private static final TextColor PRIMARY = TextColor.color(0xCA8A04);
    private static final TextColor INFORMATION = TextColor.color(0xFEF9C3);
    private static final TextColor MUTED = TextColor.color(0x94A3B8);
    private static final TextColor GREEN = TextColor.color(0x22C55E);
    private static final TextColor YELLOW = TextColor.color(0xF59E0B);
    private static final TextColor RED = TextColor.color(0xEF4444);

    @Override
    public String getName() {
        return "compatibility";
    }

    @Override
    public String getDescription() {
        return "Shows Haybale compatibility policy, plugin statuses, and per-plugin inspection";
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> construct(
        final LiteralArgumentBuilder<CommandSourceStack> base,
        final CommandBuildContext context
    ) {
        return base
            .executes(cmdContext -> {
                cmdContext.getSource().getBukkitSender().sendMessage(
                    buildSummaryComponent(HaybaleCompatibilityManager.getConfig(), HaybaleCompatibilityManager.getRegistry())
                );
                return Command.SINGLE_SUCCESS;
            })
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("plugins")
                .requires(HaybaleCommands.permission("compatibility.plugins"))
                .executes(cmdContext -> {
                    cmdContext.getSource().getBukkitSender().sendMessage(
                        buildPluginListComponent(HaybaleCompatibilityManager.getRegistry())
                    );
                    return Command.SINGLE_SUCCESS;
                }))
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("failures")
                .requires(HaybaleCommands.permission("compatibility.failures"))
                .executes(cmdContext -> {
                    cmdContext.getSource().getBukkitSender().sendMessage(
                        buildFailuresComponent(HaybaleCompatibilityManager.getRegistry())
                    );
                    return Command.SINGLE_SUCCESS;
                }))
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("inspect")
                .requires(HaybaleCommands.permission("compatibility.inspect"))
                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("plugin", StringArgumentType.word())
                    .suggests((cmdContext, builder) -> {
                        final String remaining = builder.getRemainingLowerCase();
                        for (final HaybaleCompatibilityRegistry.PluginRecord record : HaybaleCompatibilityManager.getRegistry().getAllRecords()) {
                            if (record.name().toLowerCase(java.util.Locale.ROOT).startsWith(remaining)) {
                                builder.suggest(record.name());
                            }
                        }
                        return builder.buildFuture();
                    })
                    .executes(cmdContext -> {
                        final String target = StringArgumentType.getString(cmdContext, "plugin");
                        cmdContext.getSource().getBukkitSender().sendMessage(
                            buildInspectComponent(target, HaybaleCompatibilityManager.getRegistry())
                        );
                        return Command.SINGLE_SUCCESS;
                    })))
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("reload")
                .requires(HaybaleCommands.permission("compatibility.reload"))
                .executes(cmdContext -> {
                    cmdContext.getSource().getBukkitSender().sendMessage(executeReloadComponent());
                    return Command.SINGLE_SUCCESS;
                }))
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("clear")
                .requires(HaybaleCommands.permission("compatibility.clear"))
                .executes(cmdContext -> {
                    cmdContext.getSource().getBukkitSender().sendMessage(
                        executeClearComponent(HaybaleCompatibilityManager.getRegistry())
                    );
                    return Command.SINGLE_SUCCESS;
                }));
    }

    public static Component executeClearComponent(final HaybaleCompatibilityRegistry registry) {
        final long cleared = registry.resetFailures();
        return Component.text()
            .append(Component.text("[Haybale] ", HEADER, TextDecoration.BOLD))
            .append(Component.text("Cleared " + cleared + " recorded runtime failure(s) ", GREEN))
            .append(Component.text("across " + registry.getAllRecords().size() + " evaluated plugin(s). ", INFORMATION))
            .append(Component.text("Plugin evaluations and active policy were preserved.", MUTED))
            .build();
    }

    public static Component executeReloadComponent() {
        try {
            final HaybaleCompatibilityConfig reloaded = HaybaleCompatibilityManager.reload();
            final var dab = reloaded.dab();
            return Component.text()
                .append(Component.text("[Haybale] ", HEADER, TextDecoration.BOLD))
                .append(Component.text("Reloaded config/haybale.yml ", GREEN))
                .append(Component.text(
                    "(enabled=" + reloaded.enabled()
                        + ", pluginLoading=" + reloaded.pluginLoadingMode()
                        + ", legacyAsync=" + reloaded.legacyAsyncSchedulerBridge()
                        + ", legacySync=" + reloaded.legacySyncSchedulerMode()
                        + ", dab=" + (dab.enabled() ? "on(" + dab.startDistance() + "/" + dab.maxTickFreq() + ")" : "off") + ").",
                    INFORMATION
                ))
                .appendNewline()
                .append(Component.text(
                    " Scheduler, bridge, DAB, and diagnostics changes apply immediately; plugin-loading changes apply on restart.",
                    MUTED
                ))
                .build();
        } catch (final java.io.IOException | IllegalArgumentException | org.yaml.snakeyaml.error.YAMLException ex) {
            return Component.text()
                .append(Component.text("[Haybale] ", HEADER, TextDecoration.BOLD))
                .append(Component.text("Failed to reload config/haybale.yml (keeping previous active policy): ", RED))
                .append(Component.text(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName(), YELLOW))
                .build();
        }
    }

    public static Component buildSummaryComponent(
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        final TextComponent.Builder builder = Component.text()
            .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
            .append(Component.text("Haybale Compatibility Policy", HEADER, TextDecoration.BOLD))
            .append(Component.text(" ----", MUTED, TextDecoration.BOLD))
            .appendNewline();

        builder.append(Component.text(" Mode: ", PRIMARY))
            .append(Component.text(config.enabled() ? "ENABLED" : "DISABLED", config.enabled() ? GREEN : YELLOW, TextDecoration.BOLD))
            .append(Component.text(" | Plugin Loading: ", PRIMARY))
            .append(Component.text(config.pluginLoadingMode().name(), INFORMATION))
            .appendNewline();

        builder.append(Component.text(" Scheduler: ", PRIMARY))
            .append(Component.text("legacy-async=" + config.legacyAsyncSchedulerBridge(), INFORMATION))
            .append(Component.text(", legacy-sync=" + config.legacySyncSchedulerMode().name(), INFORMATION))
            .appendNewline();

        final String overrideSummary = config.hasBridgePluginOverrides()
            ? ", overrides=" + config.bridgePluginOverrides().size()
            : "";
        builder.append(Component.text(" Bridges: ", PRIMARY))
            .append(Component.text(
                "teleportAsync=" + config.legacyTeleportAsyncBridge()
                    + ", worldTimeWeather=" + config.globalWorldTimeWeatherBridge()
                    + ", worldSettings=" + config.globalWorldSettingsBridge()
                    + ", consoleCmd=" + config.globalConsoleCommandDispatchBridge()
                    + ", entityCmd=" + config.entityCommandDispatchBridge()
                    + ", entityState=" + config.entityStateBridge()
                    + ", offRegionTps=" + config.offRegionTpsFallbackBridge()
                    + overrideSummary,
                INFORMATION
            ))
            .appendNewline();

        final var dab = config.dab();
        builder.append(Component.text(" Performance: ", PRIMARY))
            .append(Component.text(
                dab.enabled()
                    ? "dab=ON (start=" + dab.startDistance() + "b, maxFreq=" + dab.maxTickFreq() + ", mod=" + dab.activationDistMod()
                        + (dab.blacklistedEntities().isEmpty() ? "" : ", blacklist=" + dab.blacklistedEntities().size()) + ")"
                    : "dab=OFF",
                dab.enabled() ? GREEN : MUTED
            ))
            .appendNewline();

        builder.append(Component.text(" Plugins: ", PRIMARY))
            .append(Component.text("declared=" + registry.countByStatus(PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED), GREEN))
            .append(Component.text(", experimental=" + registry.countByStatus(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED), YELLOW))
            .append(Component.text(", verified=" + registry.countByStatus(PluginCompatibilityStatus.VERIFIED_COMPATIBLE), GREEN))
            .append(Component.text(", incompatible=" + registry.countByStatus(PluginCompatibilityStatus.KNOWN_INCOMPATIBLE), RED))
            .append(Component.text(", rejected=" + registry.countByStatus(PluginCompatibilityStatus.REJECTED_UNMARKED), RED))
            .appendNewline();

        builder.append(Component.text(" Runtime Failures: ", PRIMARY))
            .append(Component.text(String.valueOf(registry.totalPluginFailures()), registry.totalPluginFailures() == 0 ? GREEN : RED))
            .append(Component.text(
                " (unattributed thread violations: " + registry.unattributedThreadViolations()
                    + ", unsupported API: " + registry.unattributedUnsupportedApiErrors() + ")",
                MUTED
            ));

        return builder.build();
    }

    public static Component buildPluginListComponent(final HaybaleCompatibilityRegistry registry) {
        final Collection<HaybaleCompatibilityRegistry.PluginRecord> all = registry.getAllRecords();
        final TextComponent.Builder builder = Component.text()
            .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
            .append(Component.text("Haybale Evaluated Plugins (" + all.size() + ")", HEADER, TextDecoration.BOLD))
            .append(Component.text(" ----", MUTED, TextDecoration.BOLD));

        if (all.isEmpty()) {
            builder.appendNewline().append(Component.text(" No plugins have been evaluated yet.", MUTED));
            return builder.build();
        }

        for (final HaybaleCompatibilityRegistry.PluginRecord record : all) {
            builder.appendNewline()
                .append(Component.text(" - ", MUTED))
                .append(Component.text(record.name(), INFORMATION, TextDecoration.BOLD))
                .append(Component.text(" (" + record.version() + ") ", MUTED))
                .append(Component.text("[" + record.status().name() + "]", colorForStatus(record.status()), TextDecoration.BOLD))
                .append(Component.text(" declaredFolia=" + record.declaredFoliaSupported(), MUTED))
                .append(Component.text(" failures=" + record.totalFailures(), record.totalFailures() == 0 ? GREEN : RED));
        }

        return builder.build();
    }

    public static Component buildFailuresComponent(final HaybaleCompatibilityRegistry registry) {
        final List<HaybaleCompatibilityRegistry.PluginRecord> failing = registry.getAllRecords().stream()
            .filter(r -> r.totalFailures() > 0L)
            .sorted(java.util.Comparator.comparingLong(HaybaleCompatibilityRegistry.PluginRecord::totalFailures).reversed()
                .thenComparing(HaybaleCompatibilityRegistry.PluginRecord::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
        final long unattributedThread = registry.unattributedThreadViolations();
        final long unattributedApi = registry.unattributedUnsupportedApiErrors();

        final TextComponent.Builder builder = Component.text()
            .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
            .append(Component.text("Haybale Failing Plugins (" + failing.size() + ")", HEADER, TextDecoration.BOLD))
            .append(Component.text(" ----", MUTED, TextDecoration.BOLD));

        if (failing.isEmpty() && unattributedThread == 0L && unattributedApi == 0L) {
            builder.appendNewline().append(Component.text(" No recorded runtime failures.", GREEN));
            return builder.build();
        }

        for (final HaybaleCompatibilityRegistry.PluginRecord record : failing) {
            builder.appendNewline()
                .append(Component.text(" - ", MUTED))
                .append(Component.text(record.name(), INFORMATION, TextDecoration.BOLD))
                .append(Component.text(" [" + record.status().name() + "] ", colorForStatus(record.status())))
                .append(Component.text(
                    "total=" + record.totalFailures()
                        + " (thread=" + record.threadViolations()
                        + ", scheduler=" + record.schedulerErrors()
                        + ", api=" + record.unsupportedApiErrors()
                        + ", events=" + record.eventFailures() + ")",
                    RED
                ));
            final List<HaybaleCompatibilityRegistry.FailureSample> samples = record.recentSamples();
            if (!samples.isEmpty()) {
                final HaybaleCompatibilityRegistry.FailureSample last = samples.get(samples.size() - 1);
                builder.appendNewline()
                    .append(Component.text("   last [" + last.category().name() + "]: ", YELLOW))
                    .append(Component.text(last.message(), MUTED));
            }
        }

        if (unattributedThread > 0L || unattributedApi > 0L) {
            builder.appendNewline()
                .append(Component.text(" Unattributed: ", PRIMARY))
                .append(Component.text(
                    "threadViolations=" + unattributedThread + ", unsupportedApi=" + unattributedApi,
                    YELLOW
                ));
        }

        builder.appendNewline()
            .append(Component.text(" Run '/haybale compatibility inspect <plugin>' for recent samples.", MUTED));

        return builder.build();
    }

    public static Component buildInspectComponent(final String pluginName, final HaybaleCompatibilityRegistry registry) {
        final Optional<HaybaleCompatibilityRegistry.PluginRecord> found = registry.getRecord(pluginName);
        if (found.isEmpty()) {
            return Component.text("No compatibility record found for plugin '" + pluginName + "'.", RED);
        }

        final HaybaleCompatibilityRegistry.PluginRecord record = found.get();
        final TextComponent.Builder builder = Component.text()
            .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
            .append(Component.text("Plugin Inspection: " + record.displayName(), HEADER, TextDecoration.BOLD))
            .append(Component.text(" ----", MUTED, TextDecoration.BOLD))
            .appendNewline();

        builder.append(Component.text(" Status: ", PRIMARY))
            .append(Component.text(record.status().name(), colorForStatus(record.status()), TextDecoration.BOLD))
            .append(Component.text(" | Allowed: " + record.allowedToLoad(), INFORMATION))
            .append(Component.text(" | Declared Folia/Canvas: " + record.declaredFoliaSupported(), INFORMATION))
            .appendNewline();

        builder.append(Component.text(" Policy Reason: ", PRIMARY))
            .append(Component.text(record.decisionReason(), INFORMATION))
            .appendNewline();

        builder.append(Component.text(" Bridge Hits: ", PRIMARY))
            .append(Component.text(
                "total=" + record.totalBridgeHits()
                    + " (async=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER)
                    + ", sync=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER)
                    + ", tp=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC)
                    + ", timeWeather=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER)
                    + ", worldSettings=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS)
                    + ", consoleCmd=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND)
                    + ", entityCmd=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH)
                    + ", entityState=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE)
                    + ", tps=" + record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK) + ")",
                INFORMATION
            ))
            .appendNewline();

        builder.append(Component.text(" Runtime Failures: ", PRIMARY))
            .append(Component.text(
                "total=" + record.totalFailures()
                    + " (thread=" + record.threadViolations()
                    + ", scheduler=" + record.schedulerErrors()
                    + ", api=" + record.unsupportedApiErrors()
                    + ", events=" + record.eventFailures() + ")",
                record.totalFailures() == 0 ? GREEN : RED
            ));

        final List<HaybaleCompatibilityRegistry.FailureSample> samples = record.recentSamples();
        if (!samples.isEmpty()) {
            builder.appendNewline().append(Component.text(" Recent Failure Samples (" + samples.size() + "):", PRIMARY));
            final int start = Math.max(0, samples.size() - 5);
            for (int i = start; i < samples.size(); i++) {
                final HaybaleCompatibilityRegistry.FailureSample sample = samples.get(i);
                builder.appendNewline()
                    .append(Component.text("  [" + sample.category().name() + "] ", YELLOW))
                    .append(Component.text("(" + sample.threadName() + ") ", MUTED))
                    .append(Component.text(sample.message(), INFORMATION));
            }
        }

        final String hint = suggestHint(record);
        if (hint != null) {
            builder.appendNewline()
                .append(Component.text(" Suggested Fix: ", PRIMARY))
                .append(Component.text(hint, YELLOW));
        }

        return builder.build();
    }

    public static @org.jspecify.annotations.Nullable String suggestHint(final HaybaleCompatibilityRegistry.PluginRecord record) {
        if (record.totalFailures() <= 0L) {
            return null;
        }
        final List<HaybaleCompatibilityRegistry.FailureSample> samples = record.recentSamples();
        for (int i = samples.size() - 1; i >= 0; i--) {
            final String msg = samples.get(i).message();
            final String lower = msg.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("nosuchfielderror") || lower.contains("nosuchmethoderror") || lower.contains("currenttick")) {
                return "Uses Paper-only NMS internals. Switch to a Folia/Canvas-compatible build of this plugin.";
            }
            if (lower.contains("unloadworld") || lower.contains("createworld")) {
                return "Calls sync/off-global world lifecycle APIs. Use a Folia-native world manager (e.g. Worlds) or add to blocked-plugins.";
            }
            if (lower.contains("servertickmanager")) {
                return "Attempts to mutate global server tick rate, which is unsupported under region threading.";
            }
            if (lower.contains("reload") && samples.get(i).category() == HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API) {
                return "Calls /reload or Server#reloadData(), which is unsupported on Folia/Canvas. Restart the server or reload the plugin individually.";
            }
        }
        if (record.threadViolations() > 0L) {
            return "Cross-region block/chunk/entity access cannot be safely bridged. Check for a Folia build or add to blocked-plugins in config/haybale.yml.";
        }
        if (record.schedulerErrors() > 0L) {
            return "Legacy BukkitScheduler call rejected by policy. Check compatibility.scheduler settings in config/haybale.yml.";
        }
        if (record.unsupportedApiErrors() > 0L) {
            return "Calls a Folia-unsupported API. Check for a Folia-compatible release or report via /haybale diagnostics report.";
        }
        return null;
    }

    private static TextColor colorForStatus(final PluginCompatibilityStatus status) {
        return switch (status) {
            case DECLARED_FOLIA_SUPPORTED, VERIFIED_COMPATIBLE -> GREEN;
            case EXPERIMENTAL_APPROVED -> YELLOW;
            case KNOWN_INCOMPATIBLE, REJECTED_UNMARKED -> RED;
        };
    }
}
