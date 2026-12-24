package io.haybale.haybale.commands;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.ServerBuildInfo;
import io.papermc.paper.threadedregions.TickRegions;
import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import io.haybale.haybale.version.HaybaleVersionFetcher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.jspecify.annotations.NullMarked;

/**
 * Implements {@code /haybale diagnostics}, {@code /haybale diagnostics report}, and {@code /haybale diagnostics report json}.
 */
@NullMarked
public final class DiagnosticsSubCommand implements HaybaleSubCommand {

    private static final DateTimeFormatter FILE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final Path DEFAULT_REPORT_DIR = Path.of("logs");
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final TextColor HEADER = TextColor.color(0xFACC15);
    private static final TextColor PRIMARY = TextColor.color(0xCA8A04);
    private static final TextColor INFORMATION = TextColor.color(0xFEF9C3);
    private static final TextColor MUTED = TextColor.color(0x94A3B8);
    private static final TextColor GREEN = TextColor.color(0x22C55E);
    private static final TextColor RED = TextColor.color(0xEF4444);

    @Override
    public String getName() {
        return "diagnostics";
    }

    @Override
    public String getDescription() {
        return "Displays Haybale runtime thread-safety, scheduler, and failure diagnostics";
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> construct(
        final LiteralArgumentBuilder<CommandSourceStack> base,
        final CommandBuildContext context
    ) {
        return base
            .executes(cmdContext -> {
                cmdContext.getSource().getBukkitSender().sendMessage(
                    buildDiagnosticsComponent(HaybaleCompatibilityManager.getConfig(), HaybaleCompatibilityManager.getRegistry())
                );
                return Command.SINGLE_SUCCESS;
            })
            .then(LiteralArgumentBuilder.<CommandSourceStack>literal("report")
                .requires(HaybaleCommands.permission("diagnostics.report"))
                .executes(cmdContext -> {
                    final String report = buildPlainTextReport(
                        HaybaleCompatibilityManager.getConfig(),
                        HaybaleCompatibilityManager.getRegistry()
                    );
                    executeWriteReport(cmdContext.getSource().getBukkitSender(), report, ".txt");
                    return Command.SINGLE_SUCCESS;
                })
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("json")
                    .executes(cmdContext -> {
                        final String report = buildJsonReport(
                            HaybaleCompatibilityManager.getConfig(),
                            HaybaleCompatibilityManager.getRegistry()
                        );
                        executeWriteReport(cmdContext.getSource().getBukkitSender(), report, ".json");
                        return Command.SINGLE_SUCCESS;
                    })));
    }

    private static void executeWriteReport(final CommandSender sender, final String content, final String extension) {
        CompletableFuture.supplyAsync(() -> {
            try {
                return writeDiagnosticsReport(DEFAULT_REPORT_DIR, content, extension);
            } catch (final IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        }).whenComplete((path, thrown) -> {
            if (thrown != null) {
                final Throwable cause = thrown.getCause() != null ? thrown.getCause() : thrown;
                sender.sendMessage(Component.text()
                    .append(Component.text("[Haybale] ", HEADER, TextDecoration.BOLD))
                    .append(Component.text("Failed to write diagnostics report: ", RED))
                    .append(Component.text(cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName(), INFORMATION))
                    .build());
            } else {
                sender.sendMessage(Component.text()
                    .append(Component.text("[Haybale] ", HEADER, TextDecoration.BOLD))
                    .append(Component.text("Saved diagnostics report to ", GREEN))
                    .append(Component.text(path.toString(), INFORMATION))
                    .append(Component.text(" (ready to share on GitHub Issues or Discord).", MUTED))
                    .build());
            }
        });
    }

    public static Path writeDiagnosticsReport(final Path reportDirectory, final String reportContent) throws IOException {
        return writeDiagnosticsReport(reportDirectory, reportContent, ".txt");
    }

    public static Path writeDiagnosticsReport(
        final Path reportDirectory,
        final String reportContent,
        final String extension
    ) throws IOException {
        Files.createDirectories(reportDirectory);
        final String fileName = "haybale-diagnostics-" + FILE_TIMESTAMP.format(Instant.now()) + extension;
        final Path target = reportDirectory.resolve(fileName);
        Files.writeString(target, reportContent, StandardCharsets.UTF_8);
        return target;
    }

    public static String buildPlainTextReport(
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        net.minecraft.SharedConstants.tryDetectVersion();
        final ServerBuildInfo build = ServerBuildInfo.buildInfo();
        long threadViolations = registry.unattributedThreadViolations();
        long schedulerErrors = 0L;
        long unsupportedApi = registry.unattributedUnsupportedApiErrors();
        long eventFailures = 0L;

        final Collection<HaybaleCompatibilityRegistry.PluginRecord> allRecords = registry.getAllRecords();
        for (final HaybaleCompatibilityRegistry.PluginRecord record : allRecords) {
            threadViolations += record.threadViolations();
            schedulerErrors += record.schedulerErrors();
            unsupportedApi += record.unsupportedApiErrors();
            eventFailures += record.eventFailures();
        }
        final long totalFailures = threadViolations + schedulerErrors + unsupportedApi + eventFailures;

        final String schedulerInfo;
        if (TickRegions.hasStarted()) {
            schedulerInfo = TickRegions.getScheduler().schedulerRegistry.getEntry().name()
                + " (" + TickRegions.getScheduler().getTotalThreadCount() + " tick threads)";
        } else {
            schedulerInfo = "not-started";
        }

        final Runtime runtime = Runtime.getRuntime();
        final long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
        final long maxMb = runtime.maxMemory() == Long.MAX_VALUE ? -1L : runtime.maxMemory() / (1024L * 1024L);

        final StringBuilder sb = new StringBuilder(1024);
        sb.append("=== Haybale Diagnostics Report ===\n");
        sb.append("Generated (UTC): ").append(Instant.now()).append('\n');
        sb.append("Server: ").append(build.brandName())
            .append(" ").append(build.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL))
            .append(" (MC ").append(build.minecraftVersionName()).append(")\n");
        final ServerLoadSnapshot load = captureServerLoad();
        final String processorName = HaybaleVersionFetcher.getProcessorName();
        final String cpuSummary = processorName != null
            ? processorName + " (" + runtime.availableProcessors() + ")"
            : String.valueOf(runtime.availableProcessors());
        sb.append("Runtime: Java ").append(System.getProperty("java.version"))
            .append(" | OS: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.arch"))
            .append(" | CPU: ").append(cpuSummary)
            .append(" | Heap: ").append(usedMb).append(" MB / ").append(maxMb > 0 ? maxMb + " MB" : "unlimited").append('\n');
        sb.append("Region Scheduler: ").append(schedulerInfo);
        if (load != null) {
            sb.append(" | Worlds: ").append(load.worlds())
                .append(" | Active Regions: ").append(load.activeRegions())
                .append(" | Players: ").append(load.players());
        }
        sb.append('\n');
        sb.append('\n');
        sb.append("--- Compatibility Policy ---\n");
        sb.append("enabled: ").append(config.enabled()).append('\n');
        sb.append("pluginLoadingMode: ").append(config.pluginLoadingMode()).append('\n');
        sb.append("approvedUnmarkedPlugins: ").append(config.approvedUnmarkedPlugins()).append('\n');
        sb.append("blockedPlugins: ").append(config.blockedPlugins()).append('\n');
        sb.append("legacyAsyncBridge: ").append(config.legacyAsyncSchedulerBridge()).append('\n');
        sb.append("legacySyncMode: ").append(config.legacySyncSchedulerMode()).append('\n');
        sb.append("globalSyncApprovedPlugins: ").append(config.globalSyncApprovedPlugins()).append('\n');
        sb.append("bridges: teleportAsync=").append(config.legacyTeleportAsyncBridge())
            .append(", worldTimeWeather=").append(config.globalWorldTimeWeatherBridge())
            .append(", worldSettings=").append(config.globalWorldSettingsBridge())
            .append(", consoleCmd=").append(config.globalConsoleCommandDispatchBridge())
            .append(", entityCmd=").append(config.entityCommandDispatchBridge())
            .append(", entityState=").append(config.entityStateBridge())
            .append(", offRegionTps=").append(config.offRegionTpsFallbackBridge()).append('\n');
        if (config.hasBridgePluginOverrides()) {
            sb.append("bridgePluginOverrides: ").append(config.bridgePluginOverrides()).append('\n');
        }
        sb.append("recordRuntimeFailures: ").append(config.recordRuntimeFailures())
            .append(" (maxSamplesPerPlugin=").append(config.maxFailureSamplesPerPlugin()).append(")\n");
        sb.append('\n');
        sb.append("--- Bridge Usage ---\n");
        sb.append("total=").append(registry.totalBridgeHits())
            .append(" (asyncTasks=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER))
            .append(", syncTasks=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER))
            .append(", teleportAsync=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC))
            .append(", worldTimeWeather=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER))
            .append(", worldSettings=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS))
            .append(", consoleCmd=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND))
            .append(", entityCmd=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH))
            .append(", entityState=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE))
            .append(", offRegionTps=").append(registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK))
            .append(")\n");
        sb.append('\n');
        sb.append("--- Failure Totals ---\n");
        sb.append("total=").append(totalFailures)
            .append(" (threadViolations=").append(threadViolations)
            .append(" [unattributed=").append(registry.unattributedThreadViolations()).append(']')
            .append(", scheduler=").append(schedulerErrors)
            .append(", unsupportedApi=").append(unsupportedApi)
            .append(" [unattributed=").append(registry.unattributedUnsupportedApiErrors()).append(']')
            .append(", events=").append(eventFailures).append(")\n");
        sb.append('\n');
        sb.append("--- Evaluated Plugins (").append(allRecords.size()).append(") ---\n");
        for (final HaybaleCompatibilityRegistry.PluginRecord record : allRecords) {
            sb.append(" - ").append(record.name()).append(" (").append(record.version()).append(")")
                .append(" [").append(record.status().name()).append(']')
                .append(" declaredFolia=").append(record.declaredFoliaSupported())
                .append(" bridgeHits=").append(record.totalBridgeHits())
                .append(" (async=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER))
                .append(", sync=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER))
                .append(", tp=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC))
                .append(", timeWeather=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER))
                .append(", worldSettings=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS))
                .append(", consoleCmd=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND))
                .append(", entityCmd=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH))
                .append(", entityState=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE))
                .append(", tps=").append(record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK)).append(')')
                .append(" failures=").append(record.totalFailures())
                .append(" (thread=").append(record.threadViolations())
                .append(", scheduler=").append(record.schedulerErrors())
                .append(", api=").append(record.unsupportedApiErrors())
                .append(", events=").append(record.eventFailures()).append(")\n");
            final List<HaybaleCompatibilityRegistry.FailureSample> samples = record.recentSamples();
            if (!samples.isEmpty()) {
                final int start = Math.max(0, samples.size() - 5);
                for (int i = start; i < samples.size(); i++) {
                    final HaybaleCompatibilityRegistry.FailureSample sample = samples.get(i);
                    sb.append("    * [").append(sample.category().name()).append("] (")
                        .append(sample.threadName()).append(") ")
                        .append(sample.message()).append('\n');
                }
            }
        }
        return sb.toString();
    }

    public static String buildJsonReport(
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        net.minecraft.SharedConstants.tryDetectVersion();
        final ServerBuildInfo build = ServerBuildInfo.buildInfo();
        long threadViolations = registry.unattributedThreadViolations();
        long schedulerErrors = 0L;
        long unsupportedApi = registry.unattributedUnsupportedApiErrors();
        long eventFailures = 0L;

        final Collection<HaybaleCompatibilityRegistry.PluginRecord> allRecords = registry.getAllRecords();
        for (final HaybaleCompatibilityRegistry.PluginRecord record : allRecords) {
            threadViolations += record.threadViolations();
            schedulerErrors += record.schedulerErrors();
            unsupportedApi += record.unsupportedApiErrors();
            eventFailures += record.eventFailures();
        }
        final long totalFailures = threadViolations + schedulerErrors + unsupportedApi + eventFailures;

        final String schedulerInfo = TickRegions.hasStarted()
            ? TickRegions.getScheduler().schedulerRegistry.getEntry().name()
                + " (" + TickRegions.getScheduler().getTotalThreadCount() + " tick threads)"
            : "not-started";

        final Runtime runtime = Runtime.getRuntime();
        final long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
        final long maxMb = runtime.maxMemory() == Long.MAX_VALUE ? -1L : runtime.maxMemory() / (1024L * 1024L);
        final ServerLoadSnapshot load = captureServerLoad();
        final String processorName = HaybaleVersionFetcher.getProcessorName();

        final JsonObject root = new JsonObject();
        root.addProperty("generatedUtc", Instant.now().toString());

        final JsonObject serverObj = new JsonObject();
        serverObj.addProperty("brand", build.brandName());
        serverObj.addProperty("version", build.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL));
        serverObj.addProperty("minecraftVersion", build.minecraftVersionName());
        root.add("server", serverObj);

        final JsonObject runtimeObj = new JsonObject();
        runtimeObj.addProperty("javaVersion", System.getProperty("java.version"));
        runtimeObj.addProperty("os", System.getProperty("os.name"));
        runtimeObj.addProperty("arch", System.getProperty("os.arch"));
        if (processorName != null) {
            runtimeObj.addProperty("cpu", processorName);
        }
        runtimeObj.addProperty("cpus", runtime.availableProcessors());
        runtimeObj.addProperty("heapUsedMb", usedMb);
        runtimeObj.addProperty("heapMaxMb", maxMb);
        root.add("runtime", runtimeObj);

        final JsonObject schedulerObj = new JsonObject();
        schedulerObj.addProperty("info", schedulerInfo);
        if (load != null) {
            schedulerObj.addProperty("worlds", load.worlds());
            schedulerObj.addProperty("activeRegions", load.activeRegions());
            schedulerObj.addProperty("players", load.players());
        }
        root.add("regionScheduler", schedulerObj);

        final JsonObject policyObj = new JsonObject();
        policyObj.addProperty("enabled", config.enabled());
        policyObj.addProperty("pluginLoadingMode", config.pluginLoadingMode().name());
        policyObj.add("approvedUnmarkedPlugins", toStringArray(config.approvedUnmarkedPlugins()));
        policyObj.add("blockedPlugins", toStringArray(config.blockedPlugins()));
        policyObj.addProperty("legacyAsyncBridge", config.legacyAsyncSchedulerBridge());
        policyObj.addProperty("legacySyncMode", config.legacySyncSchedulerMode().name());
        policyObj.add("globalSyncApprovedPlugins", toStringArray(config.globalSyncApprovedPlugins()));

        final JsonObject bridgesObj = new JsonObject();
        bridgesObj.addProperty("teleportAsync", config.legacyTeleportAsyncBridge());
        bridgesObj.addProperty("worldTimeWeather", config.globalWorldTimeWeatherBridge());
        bridgesObj.addProperty("worldSettings", config.globalWorldSettingsBridge());
        bridgesObj.addProperty("consoleCmd", config.globalConsoleCommandDispatchBridge());
        bridgesObj.addProperty("entityCmd", config.entityCommandDispatchBridge());
        bridgesObj.addProperty("entityState", config.entityStateBridge());
        bridgesObj.addProperty("offRegionTps", config.offRegionTpsFallbackBridge());
        policyObj.add("bridges", bridgesObj);

        final JsonObject overridesObj = new JsonObject();
        for (final Map.Entry<String, Map<HaybaleCompatibilityRegistry.BridgeType, Boolean>> entry : config.bridgePluginOverrides().entrySet()) {
            final JsonObject pluginOverrides = new JsonObject();
            for (final Map.Entry<HaybaleCompatibilityRegistry.BridgeType, Boolean> bridgeEntry : entry.getValue().entrySet()) {
                pluginOverrides.addProperty(bridgeEntry.getKey().name(), bridgeEntry.getValue());
            }
            overridesObj.add(entry.getKey(), pluginOverrides);
        }
        policyObj.add("bridgePluginOverrides", overridesObj);
        policyObj.addProperty("recordRuntimeFailures", config.recordRuntimeFailures());
        policyObj.addProperty("maxFailureSamplesPerPlugin", config.maxFailureSamplesPerPlugin());
        root.add("policy", policyObj);

        final JsonObject usageObj = new JsonObject();
        usageObj.addProperty("total", registry.totalBridgeHits());
        usageObj.addProperty("asyncTasks", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER));
        usageObj.addProperty("syncTasks", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER));
        usageObj.addProperty("teleportAsync", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC));
        usageObj.addProperty("worldTimeWeather", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER));
        usageObj.addProperty("worldSettings", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS));
        usageObj.addProperty("consoleCmd", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND));
        usageObj.addProperty("entityCmd", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH));
        usageObj.addProperty("entityState", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE));
        usageObj.addProperty("offRegionTps", registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK));
        root.add("bridgeUsage", usageObj);

        final JsonObject failuresObj = new JsonObject();
        failuresObj.addProperty("total", totalFailures);
        failuresObj.addProperty("threadViolations", threadViolations);
        failuresObj.addProperty("unattributedThreadViolations", registry.unattributedThreadViolations());
        failuresObj.addProperty("scheduler", schedulerErrors);
        failuresObj.addProperty("unsupportedApi", unsupportedApi);
        failuresObj.addProperty("unattributedUnsupportedApi", registry.unattributedUnsupportedApiErrors());
        failuresObj.addProperty("events", eventFailures);
        root.add("failureTotals", failuresObj);

        final JsonArray pluginsArr = new JsonArray();
        for (final HaybaleCompatibilityRegistry.PluginRecord record : allRecords) {
            final JsonObject pluginObj = new JsonObject();
            pluginObj.addProperty("name", record.name());
            pluginObj.addProperty("version", record.version());
            pluginObj.addProperty("status", record.status().name());
            pluginObj.addProperty("allowedToLoad", record.allowedToLoad());
            pluginObj.addProperty("declaredFoliaSupported", record.declaredFoliaSupported());
            pluginObj.addProperty("decisionReason", record.decisionReason());

            final JsonObject pBridges = new JsonObject();
            pBridges.addProperty("total", record.totalBridgeHits());
            pBridges.addProperty("asyncTasks", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER));
            pBridges.addProperty("syncTasks", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER));
            pBridges.addProperty("teleportAsync", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC));
            pBridges.addProperty("worldTimeWeather", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER));
            pBridges.addProperty("worldSettings", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS));
            pBridges.addProperty("consoleCmd", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND));
            pBridges.addProperty("entityCmd", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH));
            pBridges.addProperty("entityState", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE));
            pBridges.addProperty("offRegionTps", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK));
            pluginObj.add("bridgeHits", pBridges);

            final JsonObject pFailures = new JsonObject();
            pFailures.addProperty("total", record.totalFailures());
            pFailures.addProperty("threadViolations", record.threadViolations());
            pFailures.addProperty("scheduler", record.schedulerErrors());
            pFailures.addProperty("unsupportedApi", record.unsupportedApiErrors());
            pFailures.addProperty("events", record.eventFailures());
            pluginObj.add("failures", pFailures);

            final JsonArray samplesArr = new JsonArray();
            for (final HaybaleCompatibilityRegistry.FailureSample sample : record.recentSamples()) {
                final JsonObject sObj = new JsonObject();
                sObj.addProperty("category", sample.category().name());
                sObj.addProperty("thread", sample.threadName());
                sObj.addProperty("message", sample.message());
                samplesArr.add(sObj);
            }
            pluginObj.add("recentSamples", samplesArr);
            pluginsArr.add(pluginObj);
        }
        root.add("plugins", pluginsArr);
        return PRETTY_GSON.toJson(root) + "\n";
    }

    private static JsonArray toStringArray(final Collection<String> items) {
        final JsonArray array = new JsonArray();
        for (final String item : items) {
            array.add(item);
        }
        return array;
    }

    public static Component buildDiagnosticsComponent(
        final HaybaleCompatibilityConfig config,
        final HaybaleCompatibilityRegistry registry
    ) {
        long threadViolations = registry.unattributedThreadViolations();
        long schedulerErrors = 0L;
        long unsupportedApi = registry.unattributedUnsupportedApiErrors();
        long eventFailures = 0L;

        for (final HaybaleCompatibilityRegistry.PluginRecord record : registry.getAllRecords()) {
            threadViolations += record.threadViolations();
            schedulerErrors += record.schedulerErrors();
            unsupportedApi += record.unsupportedApiErrors();
            eventFailures += record.eventFailures();
        }

        final String schedulerInfo;
        if (TickRegions.hasStarted()) {
            schedulerInfo = TickRegions.getScheduler().schedulerRegistry.getEntry().name()
                + " (" + TickRegions.getScheduler().getTotalThreadCount() + " tick threads)";
        } else {
            schedulerInfo = "not-started";
        }

        final Runtime runtime = Runtime.getRuntime();
        final long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
        final long maxMb = runtime.maxMemory() == Long.MAX_VALUE ? -1L : runtime.maxMemory() / (1024L * 1024L);

        final TextComponent.Builder builder = Component.text()
            .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
            .append(Component.text("Haybale Runtime Diagnostics", HEADER, TextDecoration.BOLD))
            .append(Component.text(" ----", MUTED, TextDecoration.BOLD))
            .appendNewline();

        final ServerLoadSnapshot load = captureServerLoad();
        builder.append(Component.text(" Region Scheduler: ", PRIMARY))
            .append(Component.text(schedulerInfo, INFORMATION))
            .append(Component.text(" | Telemetry: ", PRIMARY))
            .append(Component.text(config.recordRuntimeFailures() ? "ON" : "OFF", INFORMATION))
            .appendNewline();

        if (load != null) {
            builder.append(Component.text(" Server Load: ", PRIMARY))
                .append(Component.text(
                    "worlds=" + load.worlds() + ", regions=" + load.activeRegions() + ", players=" + load.players(),
                    INFORMATION
                ))
                .appendNewline();
        }

        builder.append(Component.text(" Heap: ", PRIMARY))
            .append(Component.text(usedMb + " MB / " + (maxMb > 0 ? maxMb + " MB" : "unlimited"), INFORMATION))
            .append(Component.text(" | CPUs: " + runtime.availableProcessors(), MUTED))
            .appendNewline();

        builder.append(Component.text(" Bridge Hits: ", PRIMARY))
            .append(Component.text(
                "total=" + registry.totalBridgeHits()
                    + " (async=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER)
                    + ", sync=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER)
                    + ", tp=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC)
                    + ", timeWeather=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER)
                    + ", worldSettings=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS)
                    + ", consoleCmd=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND)
                    + ", entityCmd=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH)
                    + ", entityState=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE)
                    + ", tps=" + registry.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK) + ")",
                INFORMATION
            ))
            .appendNewline();

        final long total = threadViolations + schedulerErrors + unsupportedApi + eventFailures;
        builder.append(Component.text(" Recorded Failures: ", PRIMARY))
            .append(Component.text(
                "total=" + total
                    + " (threadViolations=" + threadViolations
                    + ", scheduler=" + schedulerErrors
                    + ", unsupportedApi=" + unsupportedApi
                    + ", events=" + eventFailures + ")",
                total == 0 ? GREEN : RED
            ));

        final List<HaybaleCompatibilityRegistry.PluginRecord> topFailing = registry.getAllRecords().stream()
            .filter(r -> r.totalFailures() > 0)
            .sorted(Comparator.comparingLong(HaybaleCompatibilityRegistry.PluginRecord::totalFailures).reversed())
            .limit(5)
            .toList();

        if (!topFailing.isEmpty()) {
            builder.appendNewline().append(Component.text(" Top Failing Plugins:", PRIMARY));
            for (final HaybaleCompatibilityRegistry.PluginRecord record : topFailing) {
                builder.appendNewline()
                    .append(Component.text("  - " + record.name(), INFORMATION, TextDecoration.BOLD))
                    .append(Component.text(" [" + record.status().name() + "]: ", MUTED))
                    .append(Component.text(record.totalFailures() + " failures", RED));
            }
        }

        final List<HaybaleCompatibilityRegistry.PluginRecord> topBridged = registry.getAllRecords().stream()
            .filter(r -> r.totalBridgeHits() > 0L)
            .sorted(Comparator.comparingLong(HaybaleCompatibilityRegistry.PluginRecord::totalBridgeHits).reversed())
            .limit(5)
            .toList();

        if (!topBridged.isEmpty()) {
            builder.appendNewline().append(Component.text(" Top Bridged Plugins:", PRIMARY));
            for (final HaybaleCompatibilityRegistry.PluginRecord record : topBridged) {
                builder.appendNewline()
                    .append(Component.text("  - " + record.name(), INFORMATION, TextDecoration.BOLD))
                    .append(Component.text(
                        ": total=" + record.totalBridgeHits() + " (" + formatBridgeBreakdown(record) + ")",
                        MUTED
                    ));
            }
        }

        return builder.build();
    }

    private static String formatBridgeBreakdown(final HaybaleCompatibilityRegistry.PluginRecord record) {
        final StringBuilder sb = new StringBuilder();
        appendIfNonZero(sb, "async", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_ASYNC_SCHEDULER));
        appendIfNonZero(sb, "sync", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_SYNC_SCHEDULER));
        appendIfNonZero(sb, "tp", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC));
        appendIfNonZero(sb, "timeWeather", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER));
        appendIfNonZero(sb, "worldSettings", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS));
        appendIfNonZero(sb, "consoleCmd", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND));
        appendIfNonZero(sb, "entityCmd", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH));
        appendIfNonZero(sb, "entityState", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE));
        appendIfNonZero(sb, "tps", record.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.OFF_REGION_TPS_FALLBACK));
        return sb.toString();
    }

    private static void appendIfNonZero(final StringBuilder sb, final String label, final long value) {
        if (value <= 0L) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(", ");
        }
        sb.append(label).append('=').append(value);
    }

    private record ServerLoadSnapshot(int worlds, int activeRegions, int players) {
    }

    private static @org.jspecify.annotations.Nullable ServerLoadSnapshot captureServerLoad() {
        try {
            final net.minecraft.server.MinecraftServer server = net.minecraft.server.MinecraftServer.getServer();
            if (server == null) {
                return null;
            }
            int worlds = 0;
            final int[] regions = new int[1];
            for (final net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                worlds++;
                if (level.regioniser != null) {
                    level.regioniser.computeForAllRegions(region -> regions[0]++);
                }
            }
            final int players = server.getPlayerList() != null ? server.getPlayerCount() : 0;
            return new ServerLoadSnapshot(worlds, regions[0], players);
        } catch (final Throwable ignored) {
            return null;
        }
    }
}
