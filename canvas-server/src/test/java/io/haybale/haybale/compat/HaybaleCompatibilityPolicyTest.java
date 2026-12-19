package io.haybale.haybale.compat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleCompatibilityPolicyTest {

    @Test
    void testLoadOrCreateWritesCompatibilityDefaults(@TempDir final Path tempDir) throws Exception {
        final Path configPath = tempDir.resolve("config").resolve("haybale.yml");
        assertFalse(Files.exists(configPath));

        final HaybaleCompatibilityConfig created = HaybaleCompatibilityConfig.loadOrCreate(configPath);
        assertTrue(Files.exists(configPath));
        assertTrue(created.enabled());
        assertEquals(HaybaleCompatibilityConfig.PluginLoadingMode.ALLOW_UNMARKED, created.pluginLoadingMode());
        assertTrue(created.approvedUnmarkedPlugins().isEmpty());
        assertTrue(created.blockedPlugins().isEmpty());
        assertTrue(created.warnOnExperimentalLoad());
        assertTrue(created.legacyAsyncSchedulerBridge());
        assertEquals(HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL, created.legacySyncSchedulerMode());
        assertTrue(created.legacyTeleportAsyncBridge());
        assertTrue(created.globalWorldTimeWeatherBridge());
        assertTrue(created.offRegionTpsFallbackBridge());
        assertTrue(created.recordRuntimeFailures());
        assertEquals(HaybaleCompatibilityConfig.DEFAULT_MAX_FAILURE_SAMPLES, created.maxFailureSamplesPerPlugin());

        // Reloading the written default template must produce an equal config
        final HaybaleCompatibilityConfig reloaded = HaybaleCompatibilityConfig.load(configPath);
        assertEquals(created, reloaded);
    }

    @Test
    void testLoadParsesCustomConfiguration(@TempDir final Path tempDir) throws Exception {
        final Path configPath = tempDir.resolve("haybale.yml");
        Files.writeString(configPath, """
            compatibility:
              enabled: true
              plugin-loading:
                mode: experimental
                approved-unmarked-plugins:
                  - Essentials
                  - " WorldEdit "
                blocked-plugins:
                  - BrokenPlugin
                warn-on-experimental-load: false
              scheduler:
                legacy-async-bridge: true
                legacy-sync-mode: CALLER_REGION_OR_REJECT
                global-sync-approved-plugins:
                  - MetricsHelper
              bridges:
                legacy-teleport-async: false
                global-world-time-weather: true
                off-region-tps-fallback: false
                plugin-overrides:
                  WorldGuard:
                    legacy-teleport-async: true
                    global-world-settings: false
              diagnostics:
                record-runtime-failures: true
                max-failure-samples-per-plugin: 10
            """, StandardCharsets.UTF_8);

        final HaybaleCompatibilityConfig config = HaybaleCompatibilityConfig.load(configPath);
        assertTrue(config.enabled());
        assertEquals(HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL, config.pluginLoadingMode());
        assertTrue(config.isPluginApprovedUnmarked("essentials"));
        assertTrue(config.isPluginApprovedUnmarked("WORLDEDIT"));
        assertTrue(config.isPluginBlocked("brokenplugin"));
        assertFalse(config.warnOnExperimentalLoad());
        assertTrue(config.legacyAsyncSchedulerBridge());
        assertEquals(HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_REJECT, config.legacySyncSchedulerMode());
        assertTrue(config.isPluginApprovedGlobalSync("metricshelper"));
        assertFalse(config.legacyTeleportAsyncBridge());
        assertTrue(config.globalWorldTimeWeatherBridge());
        assertFalse(config.offRegionTpsFallbackBridge());
        assertTrue(config.hasBridgePluginOverrides());
        assertTrue(config.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, "worldguard", config.legacyTeleportAsyncBridge()));
        assertFalse(config.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, "WorldGuard", config.globalWorldSettingsBridge()));
        assertFalse(config.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, "OtherPlugin", config.legacyTeleportAsyncBridge()));
        assertTrue(config.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, "OtherPlugin", config.globalWorldSettingsBridge()));
        assertEquals(10, config.maxFailureSamplesPerPlugin());
    }

    @Test
    void testInvalidConfigValuesRejected(@TempDir final Path tempDir) throws Exception {
        final Path badEnum = tempDir.resolve("bad-enum.yml");
        Files.writeString(badEnum, """
            compatibility:
              plugin-loading:
                mode: ALLOW_ALL_UNSAFE
            """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> HaybaleCompatibilityConfig.load(badEnum));

        final Path badBounds = tempDir.resolve("bad-bounds.yml");
        Files.writeString(badBounds, """
            compatibility:
              diagnostics:
                max-failure-samples-per-plugin: 9999
            """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> HaybaleCompatibilityConfig.load(badBounds));

        final Path badBool = tempDir.resolve("bad-bool.yml");
        Files.writeString(badBool, """
            compatibility:
              enabled: "yes-please"
            """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> HaybaleCompatibilityConfig.load(badBool));

        final Path badOverrideKey = tempDir.resolve("bad-override.yml");
        Files.writeString(badOverrideKey, """
            compatibility:
              bridges:
                plugin-overrides:
                  SomePlugin:
                    not-a-real-bridge: false
            """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> HaybaleCompatibilityConfig.load(badOverrideKey));
    }

    @Test
    void testPolicyPrecedenceAndModes() {
        // Default config: compatibility enabled + ALLOW_UNMARKED allows unmarked plugins with warning
        final HaybaleCompatibilityConfig defaultConfig = HaybaleCompatibilityConfig.defaults();
        final PluginCompatibilityDecision defaultUnmarked = HaybalePluginCompatibilityPolicy.evaluate("LegacyPlugin", "LegacyPlugin v1.0", false, defaultConfig);
        assertTrue(defaultUnmarked.allowed());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, defaultUnmarked.status());
        assertTrue(defaultUnmarked.warnOnLoad());

        // Strict fallback rejects unmarked plugins
        final HaybaleCompatibilityConfig strictFallback = HaybaleCompatibilityConfig.strictFallback();

        final PluginCompatibilityDecision marked = HaybalePluginCompatibilityPolicy.evaluate("LuckPerms", "LuckPerms v5.4", true, strictFallback);
        assertTrue(marked.allowed());
        assertEquals(PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED, marked.status());
        assertFalse(marked.warnOnLoad());

        final PluginCompatibilityDecision unmarked = HaybalePluginCompatibilityPolicy.evaluate("LegacyPlugin", "LegacyPlugin v1.0", false, strictFallback);
        assertFalse(unmarked.allowed());
        assertEquals(PluginCompatibilityStatus.REJECTED_UNMARKED, unmarked.status());

        // Blocklist overrides both declared support and experimental approval
        final HaybaleCompatibilityConfig experimentalWithBlock = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("ApprovedPlugin", "BlockedApproved"),
            Set.of("BlockedMarked", "BlockedApproved"),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        );

        final PluginCompatibilityDecision blockedMarked = HaybalePluginCompatibilityPolicy.evaluate("BlockedMarked", "BlockedMarked v1.0", true, experimentalWithBlock);
        assertFalse(blockedMarked.allowed());
        assertEquals(PluginCompatibilityStatus.KNOWN_INCOMPATIBLE, blockedMarked.status());

        final PluginCompatibilityDecision blockedApproved = HaybalePluginCompatibilityPolicy.evaluate("BlockedApproved", "BlockedApproved v1.0", false, experimentalWithBlock);
        assertFalse(blockedApproved.allowed());
        assertEquals(PluginCompatibilityStatus.KNOWN_INCOMPATIBLE, blockedApproved.status());

        final PluginCompatibilityDecision approved = HaybalePluginCompatibilityPolicy.evaluate("approvedplugin", "ApprovedPlugin v2.0", false, experimentalWithBlock);
        assertTrue(approved.allowed());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, approved.status());
        assertTrue(approved.warnOnLoad());

        // Unlisted unmarked plugin must STILL be rejected in EXPERIMENTAL mode
        final PluginCompatibilityDecision unlisted = HaybalePluginCompatibilityPolicy.evaluate("RandomLegacy", "RandomLegacy v1.0", false, experimentalWithBlock);
        assertFalse(unlisted.allowed());
        assertEquals(PluginCompatibilityStatus.REJECTED_UNMARKED, unlisted.status());

        // Strict mode ignores approved-unmarked-plugins
        final HaybaleCompatibilityConfig strictWithAllowlist = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.STRICT,
            Set.of("ApprovedPlugin"),
            Set.of(),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        );
        final PluginCompatibilityDecision strictDenied = HaybalePluginCompatibilityPolicy.evaluate("ApprovedPlugin", "ApprovedPlugin v2.0", false, strictWithAllowlist);
        assertFalse(strictDenied.allowed());
        assertEquals(PluginCompatibilityStatus.REJECTED_UNMARKED, strictDenied.status());
    }

    @Test
    void testRegistryBoundsAndConcurrentFailureRecording() throws Exception {
        final HaybaleCompatibilityRegistry registry = new HaybaleCompatibilityRegistry();
        final HaybaleCompatibilityConfig config = new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("SamplePlugin"),
            Set.of(),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            5
        );

        final PluginCompatibilityDecision decision = HaybalePluginCompatibilityPolicy.evaluate("SamplePlugin", "SamplePlugin v1.0", false, config);
        registry.recordEvaluation("SamplePlugin", "SamplePlugin v1.0", "1.0", false, decision);

        final int threads = 4;
        final int perThread = 25;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch latch = new CountDownLatch(threads);
        try {
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                pool.execute(() -> {
                    try {
                        for (int i = 0; i < perThread; i++) {
                            registry.recordRuntimeFailure(
                                "sampleplugin",
                                (i % 2 == 0) ? HaybaleCompatibilityRegistry.FailureCategory.THREAD_VIOLATION : HaybaleCompatibilityRegistry.FailureCategory.SCHEDULER_UNSUPPORTED,
                                "err-" + tid + "-" + i,
                                config
                            );
                        }
                    } finally {
                        latch.countDown();
                    }
                });
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        final HaybaleCompatibilityRegistry.PluginRecord record = registry.getRecord("SAMPLEPLUGIN").orElseThrow();
        assertEquals(threads * perThread, record.totalFailures());
        assertEquals(threads * 13L, record.threadViolations());
        assertEquals(threads * 12L, record.schedulerErrors());
        assertTrue(record.recentSamples().size() <= 5, "Samples must stay bounded by maxFailureSamplesPerPlugin");
    }

    @Test
    void testManagerFallsBackToStrictDefaultsOnMalformedYaml(@TempDir final Path tempDir) throws Exception {
        final Path broken = tempDir.resolve("broken.yml");
        Files.writeString(broken, "compatibility:\n  plugin-loading:\n    mode: NOT_A_MODE\n", StandardCharsets.UTF_8);

        final HaybaleCompatibilityConfig loaded = HaybaleCompatibilityManager.init(broken);
        assertTrue(HaybaleCompatibilityManager.isInitialized());
        assertFalse(loaded.enabled());
        assertEquals(HaybaleCompatibilityConfig.PluginLoadingMode.STRICT, loaded.pluginLoadingMode());

        // Also verify syntax-invalid YAML (e.g., tab indentation) falls back safely instead of crashing startup
        final Path tabbed = tempDir.resolve("tabbed.yml");
        Files.writeString(tabbed, "compatibility:\n  plugin-loading:\n    approved-unmarked-plugins:\n\t- BadTabPlugin\n", StandardCharsets.UTF_8);
        final HaybaleCompatibilityConfig loadedTabbed = HaybaleCompatibilityManager.init(tabbed);
        assertFalse(loadedTabbed.enabled());
        assertEquals(HaybaleCompatibilityConfig.PluginLoadingMode.STRICT, loadedTabbed.pluginLoadingMode());
    }
}
