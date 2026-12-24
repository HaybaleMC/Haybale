package io.haybale.haybale.compat;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.FoliaGlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataStoreBase;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleApiCompatibilityTest {

    @Test
    void testMetadataStoreConcurrentReadsWritesAndRemovals() throws Exception {
        final MetadataStoreBase<String> store = new MetadataStoreBase<>() {
            @Override
            protected String disambiguate(final String subject, final String metadataKey) {
                return subject + ":" + metadataKey;
            }
        };

        final Plugin pluginA = Mockito.mock(Plugin.class);
        final Plugin pluginB = Mockito.mock(Plugin.class);
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final int threads = 4;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch latch = new CountDownLatch(threads);
        try {
            for (int t = 0; t < threads; t++) {
                final int id = t;
                pool.execute(() -> {
                    try {
                        for (int i = 0; i < 200; i++) {
                            final String key = "k" + (i % 5);
                            store.setMetadata("subject", key, new FixedMetadataValue(id % 2 == 0 ? pluginA : pluginB, i));
                            final List<MetadataValue> values = store.getMetadata("subject", key);
                            assertNotNull(values);
                            store.invalidateAll(pluginA);
                            if (i % 10 == 0) {
                                store.removeAll(pluginB);
                            }
                        }
                    } catch (final Throwable thrown) {
                        failure.compareAndSet(null, thrown);
                    } finally {
                        latch.countDown();
                    }
                });
            }
            assertTrue(latch.await(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertNull(failure.get(), () -> "Unexpected concurrency failure in MetadataStoreBase: " + failure.get());
    }

    @Test
    void testTimedPermissionAttachmentUsesGlobalAndEntityFoliaSchedulers() throws Exception {
        final Server previousServer = getBukkitServerField();
        try {
            final Server mockServer = Mockito.mock(Server.class);
            final PluginManager mockPm = Mockito.mock(PluginManager.class);
            final FoliaGlobalRegionScheduler globalScheduler = new FoliaGlobalRegionScheduler();
            Mockito.when(mockServer.getPluginManager()).thenReturn(mockPm);
            Mockito.when(mockServer.getGlobalRegionScheduler()).thenReturn(globalScheduler);
            Mockito.when(mockServer.getLogger()).thenReturn(java.util.logging.Logger.getLogger("TestServer"));
            Mockito.when(mockPm.getDefaultPermissions(Mockito.anyBoolean())).thenReturn(Collections.emptySet());
            setBukkitServerField(mockServer);

            final Plugin plugin = Mockito.mock(Plugin.class);
            Mockito.when(plugin.isEnabled()).thenReturn(true);
            Mockito.when(plugin.getDescription()).thenReturn(new PluginDescriptionFile("PermPlugin", "1.0", "com.example.Main"));

            // 1. Non-entity PermissibleBase -> uses GlobalRegionScheduler (no BukkitScheduler call)
            final PermissibleBase consolePermissible = new PermissibleBase(null);
            final PermissionAttachment timed = consolePermissible.addAttachment(plugin, "haybale.test.perm", true, 2);
            assertNotNull(timed);
            assertTrue(consolePermissible.hasPermission("haybale.test.perm"));

            globalScheduler.tick();
            assertTrue(consolePermissible.hasPermission("haybale.test.perm"));
            globalScheduler.tick();
            assertFalse(consolePermissible.hasPermission("haybale.test.perm"));

            // 2. Entity PermissibleBase -> uses Entity#getScheduler()
            final Entity mockEntity = Mockito.mock(Entity.class);
            final EntityScheduler mockEntityScheduler = Mockito.mock(EntityScheduler.class);
            final AtomicReference<Consumer<ScheduledTask>> captured = new AtomicReference<>();
            Mockito.when(mockEntity.getScheduler()).thenReturn(mockEntityScheduler);
            Mockito.when(mockEntityScheduler.runDelayed(Mockito.eq(plugin), Mockito.any(), Mockito.isNull(), Mockito.eq(3L)))
                .thenAnswer(inv -> {
                    captured.set(inv.getArgument(1));
                    return Mockito.mock(ScheduledTask.class);
                });

            final PermissibleBase entityPermissible = new PermissibleBase(mockEntity);
            Mockito.doAnswer(inv -> {
                entityPermissible.recalculatePermissions();
                return null;
            }).when(mockEntity).recalculatePermissions();
            Mockito.doAnswer(inv -> {
                entityPermissible.removeAttachment(inv.getArgument(0));
                return null;
            }).when(mockEntity).removeAttachment(Mockito.any());
            final PermissionAttachment entityTimed = entityPermissible.addAttachment(plugin, "haybale.entity.perm", true, 3);
            assertNotNull(entityTimed);
            assertTrue(entityPermissible.hasPermission("haybale.entity.perm"));
            assertNotNull(captured.get(), "Expected EntityScheduler#runDelayed to be invoked");

            captured.get().accept(Mockito.mock(ScheduledTask.class));
            assertFalse(entityPermissible.hasPermission("haybale.entity.perm"));
            assertEquals(Set.of(), entityPermissible.getEffectivePermissions());
        } finally {
            setBukkitServerField(previousServer);
        }
    }

    @Test
    void testGlobalTickDispatchBridgeRespectsThreadAndCompatibilityPolicy() {
        final HaybaleCompatibilityConfig previous = HaybaleCompatibilityManager.getConfig();
        HaybaleCompatibilityManager.getRegistry().resetBridgeHits();
        try {
            final java.util.List<Runnable> queued = new java.util.ArrayList<>();
            final Runnable task = () -> { };

            // Enabled: dispatches only when off global tick AND region ticking has started
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
            assertFalse(HaybaleCompatibilityManager.tryDispatchToGlobalTick(task, true, true, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchToGlobalTick(task, false, false, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchWorldSettingsToGlobalTick(task, true, true, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchWorldSettingsToGlobalTick(task, false, false, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchConsoleCommandToGlobalTick(task, true, true, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchConsoleCommandToGlobalTick(task, false, false, queued::add));
            assertTrue(queued.isEmpty());

            assertTrue(HaybaleCompatibilityManager.tryDispatchToGlobalTick(task, false, true, queued::add));
            assertTrue(HaybaleCompatibilityManager.tryDispatchWorldSettingsToGlobalTick(task, false, true, queued::add));
            assertTrue(HaybaleCompatibilityManager.tryDispatchConsoleCommandToGlobalTick(task, false, true, queued::add));
            assertEquals(3, queued.size());
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_TIME_WEATHER));
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS));
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND));

            // Disabled: never dispatches off-global so strict Folia enforcement runs untouched
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
            assertFalse(HaybaleCompatibilityManager.tryDispatchToGlobalTick(task, false, true, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchWorldSettingsToGlobalTick(task, false, true, queued::add));
            assertFalse(HaybaleCompatibilityManager.tryDispatchConsoleCommandToGlobalTick(task, false, true, queued::add));
            assertEquals(3, queued.size());
        } finally {
            HaybaleCompatibilityManager.setConfigForTesting(previous);
            HaybaleCompatibilityManager.getRegistry().resetBridgeHits();
        }
    }

    @Test
    void testLegacyTeleportAsyncBridgePolicyAndNonBlockingResolution() {
        final HaybaleCompatibilityConfig previous = HaybaleCompatibilityManager.getConfig();
        try {
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
            assertTrue(HaybaleCompatibilityManager.shouldBridgeLegacyTeleport(true));
            assertFalse(HaybaleCompatibilityManager.shouldBridgeLegacyTeleport(false));

            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
            assertFalse(HaybaleCompatibilityManager.shouldBridgeLegacyTeleport(true));
            assertFalse(HaybaleCompatibilityManager.shouldFallbackOffRegionTps());

            // Granular per-bridge toggles can disable individual bridges while compatibility.enabled stays true
            HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
                true,
                HaybaleCompatibilityConfig.PluginLoadingMode.ALLOW_UNMARKED,
                Set.of(),
                Set.of(),
                true,
                true,
                HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL,
                Set.of(),
                false,
                false,
                false,
                true,
                25
            ));
            assertFalse(HaybaleCompatibilityManager.shouldBridgeLegacyTeleport(true));
            assertFalse(HaybaleCompatibilityManager.tryDispatchToGlobalTick(() -> { }, false, true, r -> { }));
            assertFalse(HaybaleCompatibilityManager.tryDispatchWorldSettingsToGlobalTick(() -> { }, false, true, r -> { }));
            assertFalse(HaybaleCompatibilityManager.tryDispatchConsoleCommandToGlobalTick(() -> { }, false, true, r -> { }));
            assertFalse(HaybaleCompatibilityManager.shouldFallbackOffRegionTps());

            // Per-plugin bridge overrides take precedence over global bridge toggles
            final HaybaleCompatibilityConfig withOverrides = new HaybaleCompatibilityConfig(
                true,
                true,
                HaybaleCompatibilityConfig.PluginLoadingMode.ALLOW_UNMARKED,
                Set.of(),
                Set.of(),
                true,
                true,
                HaybaleCompatibilityConfig.LegacySyncSchedulerMode.CALLER_REGION_OR_GLOBAL,
                Set.of(),
                true,
                true,
                true,
                true,
                true,
                java.util.Map.of("specialplugin", java.util.Map.of(
                    HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, false,
                    HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, false
                )),
                true,
                25
            );
            assertFalse(withOverrides.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, "SpecialPlugin", true));
            assertFalse(withOverrides.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS, "SPECIALPLUGIN", true));
            assertTrue(withOverrides.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND, "SpecialPlugin", true));
            assertTrue(withOverrides.isBridgeEnabledForPlugin(HaybaleCompatibilityRegistry.BridgeType.LEGACY_TELEPORT_ASYNC, "RegularPlugin", true));

            // Non-blocking resolution: in-flight returns true immediately without blocking
            final java.util.concurrent.CompletableFuture<Boolean> inFlight = new java.util.concurrent.CompletableFuture<>();
            assertTrue(HaybaleCompatibilityManager.resolveLegacyTeleportFuture(inFlight));
            assertTrue(HaybaleCompatibilityManager.resolveLegacyTeleportFuture(java.util.concurrent.CompletableFuture.completedFuture(Boolean.TRUE)));
            assertFalse(HaybaleCompatibilityManager.resolveLegacyTeleportFuture(java.util.concurrent.CompletableFuture.completedFuture(Boolean.FALSE)));
            assertFalse(HaybaleCompatibilityManager.resolveLegacyTeleportFuture(java.util.concurrent.CompletableFuture.completedFuture(null)));
        } finally {
            HaybaleCompatibilityManager.setConfigForTesting(previous);
        }
    }

    @Test
    void testEntityCommandDispatchBridgeAndReadOnlyTickManagerPolicy() {
        final HaybaleCompatibilityConfig previous = HaybaleCompatibilityManager.getConfig();
        HaybaleCompatibilityManager.getRegistry().resetBridgeHits();
        try {
            final java.util.List<java.util.function.Consumer<net.minecraft.world.entity.Entity>> scheduled = new java.util.ArrayList<>();
            final java.util.function.Consumer<net.minecraft.world.entity.Entity> task = e -> { };

            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
            assertTrue(HaybaleCompatibilityManager.shouldBridgeReadOnlyTickManager());

            // On owning entity tick thread or before TickRegions starts -> never bridges
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityCommand(task, true, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityCommand(task, false, false, c -> {
                scheduled.add(c);
                return true;
            }));
            assertTrue(scheduled.isEmpty());

            // Off-region when active -> schedules and records ENTITY_COMMAND_DISPATCH hit
            assertTrue(HaybaleCompatibilityManager.tryDispatchEntityCommand(task, false, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertEquals(1, scheduled.size());
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH));

            // Retired entity (scheduler returns false) -> returns false and does not record a hit
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityCommand(task, false, true, c -> false));
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH));

            // Disabled config -> never bridges and read-only TickManager bridge turns off
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
            assertFalse(HaybaleCompatibilityManager.shouldBridgeReadOnlyTickManager());
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityCommand(task, false, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityState(task, false, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertEquals(1, scheduled.size());

            // Entity state bridge: on-region never bridges; off-region schedules and records ENTITY_STATE_BRIDGE hit
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityState(task, true, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityState(task, false, false, c -> {
                scheduled.add(c);
                return true;
            }));
            assertTrue(HaybaleCompatibilityManager.tryDispatchEntityState(task, false, true, c -> {
                scheduled.add(c);
                return true;
            }));
            assertEquals(2, scheduled.size());
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE));
            assertFalse(HaybaleCompatibilityManager.tryDispatchEntityState(task, false, true, c -> false));
            assertEquals(1L, HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE));
        } finally {
            HaybaleCompatibilityManager.setConfigForTesting(previous);
            HaybaleCompatibilityManager.getRegistry().resetBridgeHits();
        }
    }

    @Test
    void testFoliaSchedulerZeroInitialDelayCompatibility() {
        final HaybaleCompatibilityConfig previous = HaybaleCompatibilityManager.getConfig();
        try {
            final FoliaGlobalRegionScheduler globalScheduler = new FoliaGlobalRegionScheduler();
            final Plugin plugin = Mockito.mock(Plugin.class);
            Mockito.when(plugin.isEnabled()).thenReturn(true);

            // Enabled: 0L delay clamps to 1L ("next tick"), while negative delays still throw
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
            final java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
            final ScheduledTask delayed = globalScheduler.runDelayed(plugin, t -> runs.incrementAndGet(), 0L);
            final ScheduledTask repeating = globalScheduler.runAtFixedRate(plugin, t -> runs.incrementAndGet(), 0L, 1L);
            assertNotNull(delayed);
            assertNotNull(repeating);
            globalScheduler.tick();
            assertEquals(2, runs.get());
            repeating.cancel();

            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> globalScheduler.runDelayed(plugin, t -> { }, -1L));
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> globalScheduler.runAtFixedRate(plugin, t -> { }, -1L, 1L));

            // Disabled: strict Folia behavior (0L throws)
            HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> globalScheduler.runDelayed(plugin, t -> { }, 0L));
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> globalScheduler.runAtFixedRate(plugin, t -> { }, 0L, 1L));
        } finally {
            HaybaleCompatibilityManager.setConfigForTesting(previous);
        }
    }

    private static Server getBukkitServerField() throws Exception {
        final Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        return (Server) field.get(null);
    }

    private static void setBukkitServerField(final Server server) throws Exception {
        final Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, server);
    }
}
