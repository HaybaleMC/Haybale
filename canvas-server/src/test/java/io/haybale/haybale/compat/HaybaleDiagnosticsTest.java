package io.haybale.haybale.compat;

import ca.spottedleaf.moonrise.common.util.TickThread;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import io.haybale.haybale.commands.CompatibilitySubCommand;
import io.haybale.haybale.commands.DiagnosticsSubCommand;
import io.haybale.haybale.commands.HaybaleCommands;
import java.util.Set;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.commands.CommandSourceStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleDiagnosticsTest {

    @org.junit.jupiter.api.BeforeAll
    static void detectVersion() {
        net.minecraft.SharedConstants.tryDetectVersion();
    }

    @BeforeEach
    void resetBefore() {
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
        HaybaleCompatibilityManager.getRegistry().clear();
    }

    @AfterEach
    void resetAfter() {
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
        HaybaleCompatibilityManager.getRegistry().clear();
    }

    @Test
    void testAllHaybaleCommandNodesRegistered() {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        HaybaleCommands.INSTANCE.build(dispatcher, null);

        final CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("haybale");
        assertNotNull(root);
        assertNotNull(root.getChild("version"));
        final CommandNode<CommandSourceStack> diagnostics = root.getChild("diagnostics");
        assertNotNull(diagnostics);
        final CommandNode<CommandSourceStack> report = diagnostics.getChild("report");
        assertNotNull(report);
        assertNotNull(report.getChild("json"));

        final CommandSourceStack reportAllowed = Mockito.mock(CommandSourceStack.class);
        Mockito.when(reportAllowed.hasPermission(
            net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN,
            "haybale.command.diagnostics.report"
        )).thenReturn(true);
        assertTrue(report.canUse(reportAllowed));

        final CommandSourceStack reportDenied = Mockito.mock(CommandSourceStack.class);
        Mockito.when(reportDenied.hasPermission(
            net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN,
            "haybale.command.diagnostics.report"
        )).thenReturn(false);
        assertTrue(!report.canUse(reportDenied));

        final CommandNode<CommandSourceStack> compat = root.getChild("compatibility");
        assertNotNull(compat);
        assertNotNull(compat.getChild("plugins"));
        final CommandNode<CommandSourceStack> failures = compat.getChild("failures");
        assertNotNull(failures);
        assertNotNull(compat.getChild("reload"));
        final CommandNode<CommandSourceStack> clear = compat.getChild("clear");
        assertNotNull(clear);
        final CommandNode<CommandSourceStack> inspect = compat.getChild("inspect");
        assertNotNull(inspect);
        assertNotNull(inspect.getChild("plugin"));

        // Verify permission check for /haybale compatibility clear uses haybale.command.compatibility.clear
        final CommandSourceStack allowedSource = Mockito.mock(CommandSourceStack.class);
        Mockito.when(allowedSource.hasPermission(
            net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN,
            "haybale.command.compatibility.clear"
        )).thenReturn(true);
        assertTrue(clear.canUse(allowedSource));

        final CommandSourceStack deniedSource = Mockito.mock(CommandSourceStack.class);
        Mockito.when(deniedSource.hasPermission(
            net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN,
            "haybale.command.compatibility.clear"
        )).thenReturn(false);
        assertTrue(!clear.canUse(deniedSource));
    }

    @Test
    void testCompatibilityAndDiagnosticsFormattingDistinguishesAllStatuses() {
        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("LegacyExp"),
            Set.of("BlockedMod"),
            true,
            true,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_REJECT,
            Set.of(),
            true,
            10
        );
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();

        registry.recordEvaluation("FoliaNative", "FoliaNative v1.0", "1.0", true,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED, "declared", false));
        registry.recordEvaluation("LegacyExp", "LegacyExp v2.0", "2.0", false,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, "explicitly approved", true));
        registry.recordEvaluation("BlockedMod", "BlockedMod v3.0", "3.0", true,
            new PluginCompatibilityDecision(false, PluginCompatibilityStatus.KNOWN_INCOMPATIBLE, "blocked", false));
        registry.recordEvaluation("RejectedMod", "RejectedMod v4.0", "4.0", false,
            new PluginCompatibilityDecision(false, PluginCompatibilityStatus.REJECTED_UNMARKED, "unmarked", false));

        registry.recordRuntimeFailure("LegacyExp", HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION, "cross-region block write", config);
        registry.recordRuntimeFailure("LegacyExp", HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API, "Entity#teleport", config);

        final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();

        final String summary = plain.serialize(CompatibilitySubCommand.buildSummaryComponent(config, registry));
        assertTrue(summary.contains("ENABLED"), summary);
        assertTrue(summary.contains("EXPERIMENTAL"), summary);
        assertTrue(summary.contains("declared=1"), summary);
        assertTrue(summary.contains("experimental=1"), summary);
        assertTrue(summary.contains("incompatible=1"), summary);
        assertTrue(summary.contains("rejected=1"), summary);

        final String pluginList = plain.serialize(CompatibilitySubCommand.buildPluginListComponent(registry));
        assertTrue(pluginList.contains("FoliaNative"), pluginList);
        assertTrue(pluginList.contains("[DECLARED_FOLIA_SUPPORTED]"), pluginList);
        assertTrue(pluginList.contains("[EXPERIMENTAL_APPROVED]"), pluginList);
        assertTrue(pluginList.contains("[KNOWN_INCOMPATIBLE]"), pluginList);
        assertTrue(pluginList.contains("[REJECTED_UNMARKED]"), pluginList);

        final String inspect = plain.serialize(CompatibilitySubCommand.buildInspectComponent("legacyexp", registry));
        assertTrue(inspect.contains("LegacyExp v2.0"), inspect);
        assertTrue(inspect.contains("EXPERIMENTAL_APPROVED"), inspect);
        assertTrue(inspect.contains("Declared Folia/Canvas: false"), inspect);
        assertTrue(inspect.contains("thread=1"), inspect);
        assertTrue(inspect.contains("api=1"), inspect);
        assertTrue(inspect.contains("cross-region block write"), inspect);

        final String missing = plain.serialize(CompatibilitySubCommand.buildInspectComponent("NoSuchPlugin", registry));
        assertTrue(missing.contains("No compatibility record found"), missing);

        final String diagnostics = plain.serialize(DiagnosticsSubCommand.buildDiagnosticsComponent(config, registry));
        assertTrue(diagnostics.contains("threadViolations=1"), diagnostics);
        assertTrue(diagnostics.contains("unsupportedApi=1"), diagnostics);
        assertTrue(diagnostics.contains("LegacyExp"), diagnostics);
    }

    @Test
    void testEventFailureClassificationAndTickThreadTelemetryPreservesEnforcement() {
        final HaybaleCompatibilityRegistry registry = HaybaleCompatibilityManager.getRegistry();
        final Plugin plugin = Mockito.mock(Plugin.class);
        Mockito.when(plugin.getName()).thenReturn("FaultyPlugin");
        registry.recordEvaluation("FaultyPlugin", "FaultyPlugin v1.0", "1.0", false,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, "test", false));

        HaybaleFailureAttribution.recordEventFailure(plugin, "PlayerMoveEvent", new IllegalStateException("Thread failed main thread check"));
        HaybaleFailureAttribution.recordEventFailure(plugin, "PlayerInteractEvent", new UnsupportedOperationException("Must use teleportAsync"));
        HaybaleFailureAttribution.recordEventFailure(plugin, "BlockBreakEvent", new NullPointerException("boom"));

        final HaybaleCompatibilityRegistry.PluginRecord rec = registry.getRecord("FaultyPlugin").orElseThrow();
        assertEquals(3L, rec.totalFailures());
        assertEquals(1L, rec.threadViolations());
        assertEquals(1L, rec.unsupportedApiErrors());
        assertEquals(1L, rec.eventFailures());

        // TickThread.ensureTickThread MUST still throw IllegalStateException and record telemetry
        final long before = registry.unattributedThreadViolations();
        assertThrows(IllegalStateException.class, () -> TickThread.ensureTickThread("hb06-unit-test-check"));
        assertEquals(before + 1L, registry.unattributedThreadViolations());
    }

    @Test
    void testCompatibilityReloadAppliesValidChangesAndPreservesActiveConfigOnError(
        @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir
    ) throws Exception {
        final java.nio.file.Path cfg = tempDir.resolve("haybale.yml");
        java.nio.file.Files.writeString(cfg, """
            compatibility:
              enabled: true
              plugin-loading:
                mode: ALLOW_UNMARKED
              scheduler:
                legacy-async-bridge: true
                legacy-sync-mode: CALLER_REGION_OR_GLOBAL
            """, java.nio.charset.StandardCharsets.UTF_8);

        HaybaleCompatibilityManager.init(cfg);
        assertEquals(HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL,
            HaybaleCompatibilityManager.getConfig().legacySyncSchedulerMode());

        // Update file on disk and reload
        java.nio.file.Files.writeString(cfg, """
            compatibility:
              enabled: true
              plugin-loading:
                mode: STRICT
              scheduler:
                legacy-async-bridge: false
                legacy-sync-mode: REJECT
            """, java.nio.charset.StandardCharsets.UTF_8);

        final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        final String okMsg = plain.serialize(CompatibilitySubCommand.executeReloadComponent());
        assertTrue(okMsg.contains("Reloaded config/haybale.yml"), okMsg);
        assertEquals(HaybaleCompatibilityConfig.PluginLoadingMode.STRICT,
            HaybaleCompatibilityManager.getConfig().pluginLoadingMode());
        assertEquals(HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            HaybaleCompatibilityManager.getConfig().legacySyncSchedulerMode());

        // Write invalid YAML -> reload reports error AND preserves the previously active valid config
        java.nio.file.Files.writeString(cfg, "compatibility:\n\t- invalid-tab\n", java.nio.charset.StandardCharsets.UTF_8);
        final String errMsg = plain.serialize(CompatibilitySubCommand.executeReloadComponent());
        assertTrue(errMsg.contains("Failed to reload config/haybale.yml"), errMsg);
        assertEquals(HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            HaybaleCompatibilityManager.getConfig().legacySyncSchedulerMode());
    }

    @Test
    void testUnsupportedApiAttributionRespectsConfigAndPreservesException() throws Exception {
        final HaybaleCompatibilityRegistry registry = HaybaleCompatibilityManager.getRegistry();
        assertEquals(0L, registry.unattributedUnsupportedApiErrors());

        HaybaleFailureAttribution.recordUnsupportedApi("CraftServer#unloadWorld", "Unsupported in region threading");
        assertEquals(1L, registry.unattributedUnsupportedApiErrors());

        // CraftServerTickManager: read-only getters succeed when compatibility is enabled, while mutators throw + record telemetry
        final Class<?> tickManagerClass = Class.forName("org.bukkit.craftbukkit.CraftServerTickManager");
        final var ctor = tickManagerClass.getDeclaredConstructor(net.minecraft.server.ServerTickRateManager.class);
        ctor.setAccessible(true);
        final net.minecraft.server.ServerTickRateManager nmsTickRate = new net.minecraft.server.ServerTickRateManager(null);
        final org.bukkit.ServerTickManager tickManager = (org.bukkit.ServerTickManager) ctor.newInstance(nmsTickRate);
        assertEquals(20.0F, tickManager.getTickRate());
        assertTrue(tickManager.isRunningNormally());
        assertTrue(!tickManager.isFrozen());
        assertTrue(!tickManager.isStepping());
        assertTrue(!tickManager.isSprinting());
        assertEquals(0, tickManager.getFrozenTicksToRun());
        assertTrue(!tickManager.isFrozen(Mockito.mock(org.bukkit.entity.Entity.class)));
        assertThrows(UnsupportedOperationException.class, () -> tickManager.setTickRate(10.0F));
        assertThrows(UnsupportedOperationException.class, () -> tickManager.setFrozen(true));
        assertEquals(3L, registry.unattributedUnsupportedApiErrors());

        final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        final String diagnostics = plain.serialize(
            DiagnosticsSubCommand.buildDiagnosticsComponent(HaybaleCompatibilityManager.getConfig(), registry)
        );
        assertTrue(diagnostics.contains("unsupportedApi=3"), diagnostics);

        // When compatibility is disabled, read-only getters also revert to strict UnsupportedOperationException
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
        assertThrows(UnsupportedOperationException.class, tickManager::isFrozen);
        assertEquals(4L, registry.unattributedUnsupportedApiErrors());

        // When recordRuntimeFailures is disabled, telemetry becomes a no-op while exceptions remain untouched
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.STRICT,
            Set.of(),
            Set.of(),
            true,
            true,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            false,
            10
        ));
        assertThrows(UnsupportedOperationException.class, () -> tickManager.stepGameIfFrozen(1));
        assertEquals(4L, registry.unattributedUnsupportedApiErrors());
    }

    @Test
    void testStartupSummaryFormattingAndCompatibilityClearResetsOnlyFailureCounters() {
        final HaybaleCompatibilityConfig config = HaybaleCompatibilityConfig.defaults();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();

        registry.recordEvaluation("FoliaPlugin", "FoliaPlugin v1.0", "1.0", true,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED, "declared", false));
        registry.recordEvaluation("LegacyPlugin", "LegacyPlugin v2.0", "2.0", false,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, "allowed", true));
        registry.recordRuntimeFailure("LegacyPlugin", HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API, "CraftEntity#teleport", config);
        registry.recordRuntimeFailure("LegacyPlugin", HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION, "off-region", config);
        registry.recordUnattributedThreadViolation(config);
        registry.recordUnattributedUnsupportedApi(config);

        final String startupSummary = HaybaleCompatibilityManager.formatStartupSummary(config, registry);
        assertTrue(startupSummary.contains("mode=ENABLED"), startupSummary);
        assertTrue(startupSummary.contains("pluginLoading=ALLOW_UNMARKED"), startupSummary);
        assertTrue(startupSummary.contains("evaluated=2"), startupSummary);
        assertTrue(startupSummary.contains("declared=1"), startupSummary);
        assertTrue(startupSummary.contains("experimental=1"), startupSummary);
        assertTrue(startupSummary.contains("startupFailures=4"), startupSummary);

        final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        final String clearMsg = plain.serialize(CompatibilitySubCommand.executeClearComponent(registry));
        assertTrue(clearMsg.contains("Cleared 4 recorded runtime failure(s)"), clearMsg);
        assertTrue(clearMsg.contains("across 2 evaluated plugin(s)"), clearMsg);

        // Failure counters & samples cleared, while evaluated plugin records remain intact
        assertEquals(0L, registry.totalPluginFailures());
        assertEquals(0L, registry.unattributedThreadViolations());
        assertEquals(0L, registry.unattributedUnsupportedApiErrors());
        assertEquals(2, registry.getAllRecords().size());
        final HaybaleCompatibilityRegistry.PluginRecord legacyRecord = registry.getRecord("LegacyPlugin").orElseThrow();
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, legacyRecord.status());
        assertEquals(0L, legacyRecord.totalFailures());
        assertEquals(0L, legacyRecord.unsupportedApiErrors());
        assertEquals(0L, legacyRecord.threadViolations());
        assertTrue(legacyRecord.recentSamples().isEmpty());
    }

    @Test
    void testDiagnosticsPlainTextReportFormattingAndFileExport(
        @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir
    ) throws Exception {
        final HaybaleCompatibilityConfig config = HaybaleCompatibilityConfig.defaults();
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        registry.recordEvaluation("LegacyPlugin", "LegacyPlugin v2.0", "2.0", false,
            new PluginCompatibilityDecision(true, PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, "allowed", true));
        registry.recordRuntimeFailure("LegacyPlugin", HaybaleCompatibilityRegistry.FailureCategory.UNSUPPORTED_API, "CraftServer#unloadWorld", config);

        registry.recordPluginLegacyTask("LegacyPlugin", false);
        registry.recordPluginLegacyTask("LegacyPlugin", true);
        registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, "LegacyPlugin");
        registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, "LegacyPlugin");
        registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH, "LegacyPlugin");
        registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE, "LegacyPlugin");
        registry.recordBridgeHit(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND);

        final String report = DiagnosticsSubCommand.buildPlainTextReport(config, registry);
        assertTrue(report.contains("=== Haybale Diagnostics Report ==="), report);
        assertTrue(report.contains("bridges: teleportAsync=true, worldTimeWeather=true, worldSettings=true, consoleCmd=true, entityCmd=true, entityState=true, offRegionTps=true"), report);
        assertTrue(report.contains("--- Bridge Usage ---"), report);
        assertTrue(report.contains("total=7 (asyncTasks=1, syncTasks=1, teleportAsync=1, worldTimeWeather=0, worldSettings=1, consoleCmd=1, entityCmd=1, entityState=1, offRegionTps=0)"), report);
        assertTrue(report.contains("LegacyPlugin (2.0) [EXPERIMENTAL_APPROVED] declaredFolia=false bridgeHits=6 (async=1, sync=1, tp=1, timeWeather=0, worldSettings=1, consoleCmd=0, entityCmd=1, entityState=1, tps=0)"), report);
        assertTrue(report.contains("CraftServer#unloadWorld"), report);

        final String inspect = PlainTextComponentSerializer.plainText().serialize(
            CompatibilitySubCommand.buildInspectComponent("LegacyPlugin", registry)
        );
        assertTrue(inspect.contains("Bridge Hits: total=6 (async=1, sync=1, tp=1, timeWeather=0, worldSettings=1, consoleCmd=0, entityCmd=1, entityState=1, tps=0)"), inspect);
        assertTrue(inspect.contains("Suggested Fix:"), inspect);
        assertTrue(inspect.contains("world manager"), inspect);

        final String diagnostics = PlainTextComponentSerializer.plainText().serialize(
            DiagnosticsSubCommand.buildDiagnosticsComponent(config, registry)
        );
        assertTrue(diagnostics.contains("Bridge Hits: total=7"), diagnostics);
        assertTrue(diagnostics.contains("Top Bridged Plugins:"), diagnostics);
        assertTrue(diagnostics.contains("LegacyPlugin: total=6 (async=1, sync=1, tp=1, worldSettings=1, entityCmd=1, entityState=1)"), diagnostics);

        // Verify JSON diagnostics report produces valid structured JSON
        final String jsonReport = DiagnosticsSubCommand.buildJsonReport(config, registry);
        final com.google.gson.JsonObject parsed = com.google.gson.JsonParser.parseString(jsonReport).getAsJsonObject();
        assertEquals(7L, parsed.getAsJsonObject("bridgeUsage").get("total").getAsLong());
        assertEquals(1L, parsed.getAsJsonObject("bridgeUsage").get("entityCmd").getAsLong());
        assertEquals(1L, parsed.getAsJsonObject("bridgeUsage").get("entityState").getAsLong());
        assertEquals(1L, parsed.getAsJsonObject("failureTotals").get("total").getAsLong());
        final com.google.gson.JsonObject pluginJson = parsed.getAsJsonArray("plugins").get(0).getAsJsonObject();
        assertEquals("LegacyPlugin", pluginJson.get("name").getAsString());
        assertEquals(6L, pluginJson.getAsJsonObject("bridgeHits").get("total").getAsLong());
        assertEquals(1L, pluginJson.getAsJsonObject("bridgeHits").get("teleportAsync").getAsLong());
        assertEquals(1L, pluginJson.getAsJsonObject("bridgeHits").get("worldSettings").getAsLong());
        assertEquals(1L, pluginJson.getAsJsonObject("bridgeHits").get("entityCmd").getAsLong());
        assertEquals(1L, pluginJson.getAsJsonObject("bridgeHits").get("entityState").getAsLong());

        final java.nio.file.Path writtenJson = DiagnosticsSubCommand.writeDiagnosticsReport(tempDir.resolve("logs"), jsonReport, ".json");
        assertTrue(java.nio.file.Files.exists(writtenJson));
        assertTrue(writtenJson.getFileName().toString().endsWith(".json"));
        assertEquals(jsonReport, java.nio.file.Files.readString(writtenJson, java.nio.charset.StandardCharsets.UTF_8));

        final String failuresOnly = PlainTextComponentSerializer.plainText().serialize(
            CompatibilitySubCommand.buildFailuresComponent(registry)
        );
        assertTrue(failuresOnly.contains("Haybale Failing Plugins (1)"), failuresOnly);
        assertTrue(failuresOnly.contains("LegacyPlugin"), failuresOnly);
        assertTrue(failuresOnly.contains("CraftServer#unloadWorld"), failuresOnly);

        // Verify empty failures output cleanly
        final String emptyFailures = PlainTextComponentSerializer.plainText().serialize(
            CompatibilitySubCommand.buildFailuresComponent(new HaybaleCompatibilityRegistry())
        );
        assertTrue(emptyFailures.contains("No recorded runtime failures"), emptyFailures);

        // Verify known-incompatible advisories only fire for unmarked plugins
        assertNotNull(HaybalePluginLoadGate.getKnownIncompatibilityAdvisory("Multiverse-Core", false));
        assertNotNull(HaybalePluginLoadGate.getKnownIncompatibilityAdvisory("FastAsyncWorldEdit", false));
        assertEquals(null, HaybalePluginLoadGate.getKnownIncompatibilityAdvisory("Multiverse-Core", true));
        assertEquals(null, HaybalePluginLoadGate.getKnownIncompatibilityAdvisory("LuckPerms", false));

        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
        assertEquals("ALLOW_UNMARKED", HaybaleCompatibilityManager.getBStatsCompatibilityMode());
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
        assertEquals("DISABLED", HaybaleCompatibilityManager.getBStatsCompatibilityMode());

        final java.nio.file.Path written = DiagnosticsSubCommand.writeDiagnosticsReport(tempDir.resolve("logs"), report);
        assertTrue(java.nio.file.Files.exists(written));
        assertTrue(written.getFileName().toString().startsWith("haybale-diagnostics-"));
        assertEquals(report, java.nio.file.Files.readString(written, java.nio.charset.StandardCharsets.UTF_8));
    }
}
