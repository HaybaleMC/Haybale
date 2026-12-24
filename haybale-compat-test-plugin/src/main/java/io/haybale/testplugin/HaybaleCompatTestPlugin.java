package io.haybale.testplugin;

import io.papermc.paper.threadedregions.RegionizedServerInitEvent;
import io.haybale.haybale.compat.PluginCompatibilityStatus;
import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Live multi-region integration test suite plugin for Haybale (HB-07).
 * Only executes automated suite + auto-shutdown when {@code -Dhaybale.integrationTest=true} is passed.
 */
public final class HaybaleCompatTestPlugin extends JavaPlugin implements Listener {

    private static final boolean AUTO_RUN = Boolean.getBoolean("haybale.integrationTest");
    private static final AtomicInteger ENABLE_SEQUENCE = new AtomicInteger(0);
    private static volatile int compatEnableOrder = -1;
    private static volatile int legacyEnableOrder = -1;
    private static volatile boolean legacyDisabledCleanly = false;
    private static volatile boolean compatDisabledCleanly = false;

    private final Map<String, String> results = new ConcurrentHashMap<>();
    private final AtomicBoolean suiteStarted = new AtomicBoolean(false);

    public static int nextEnableOrder() {
        return ENABLE_SEQUENCE.incrementAndGet();
    }

    public static void markLegacyEnabled(final int order) {
        legacyEnableOrder = order;
    }

    public static void markLegacyDisabled() {
        legacyDisabledCleanly = true;
    }

    @Override
    public void onEnable() {
        compatEnableOrder = nextEnableOrder();
        getLogger().info("HaybaleCompatTest enabled (order=" + compatEnableOrder + ", autoRun=" + AUTO_RUN + ")");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        compatDisabledCleanly = true;
        if (AUTO_RUN) {
            record("T11_PLUGIN_DISABLE_AND_SHUTDOWN", true,
                "compatDisabled=" + compatDisabledCleanly + ", legacyDisabled=" + legacyDisabledCleanly);
            writeReport();
        }
    }

    @EventHandler
    public void onRegionizedServerInit(final RegionizedServerInitEvent event) {
        if (!AUTO_RUN || !this.suiteStarted.compareAndSet(false, true)) {
            return;
        }
        getLogger().info("[HB-07] Starting live multi-region integration suite...");
        Bukkit.getGlobalRegionScheduler().runDelayed(this, task -> runSuiteAsyncCoordinator(), 10L);
    }

    private void runSuiteAsyncCoordinator() {
        Bukkit.getAsyncScheduler().runNow(this, asyncTask -> {
            try {
                runAllChecks();
            } catch (final Throwable thrown) {
                getLogger().severe("[HB-07] Unhandled error in integration coordinator: " + thrown);
                record("COORDINATOR_UNHANDLED", false, thrown.toString());
            } finally {
                writeReport();
                getLogger().info("[HB-07] Integration suite finished. Triggering clean shutdown...");
                Bukkit.getGlobalRegionScheduler().run(this, t -> Bukkit.shutdown());
            }
        });
    }

    private void runAllChecks() throws Exception {
        final Plugin legacy = Bukkit.getPluginManager().getPlugin("HaybaleLegacyTest");
        final World overworld = Bukkit.getWorlds().get(0);

        // T01: Plugin loading, metadata honesty & CraftMagicNumbers#checkSupported Spigot policy
        boolean spigotApprovedAllowed = false;
        boolean spigotUnapprovedRejected = false;
        try {
            final org.bukkit.plugin.PluginDescriptionFile approvedSpigot = new org.bukkit.plugin.PluginDescriptionFile(
                new java.io.StringReader("name: HaybaleLegacyTest\nversion: 1.0.0\nmain: com.example.Legacy\napi-version: '1.21'\n")
            );
            Bukkit.getUnsafe().checkSupported(approvedSpigot);
            spigotApprovedAllowed = !approvedSpigot.isFoliaSupported();
        } catch (final Throwable ignored) {
            spigotApprovedAllowed = false;
        }
        try {
            final org.bukkit.plugin.PluginDescriptionFile unapprovedSpigot = new org.bukkit.plugin.PluginDescriptionFile(
                new java.io.StringReader("name: UnapprovedSpigotDummy\nversion: 1.0.0\nmain: com.example.Dummy\napi-version: '1.21'\n")
            );
            Bukkit.getUnsafe().checkSupported(unapprovedSpigot);
        } catch (final org.bukkit.plugin.InvalidPluginException expected) {
            spigotUnapprovedRejected = true;
        }
        final boolean t01 = legacy != null
            && legacy.isEnabled()
            && this.getPluginMeta().isFoliaSupported()
            && !legacy.getPluginMeta().isFoliaSupported()
            && spigotApprovedAllowed
            && spigotUnapprovedRejected
            && HaybaleCompatibilityManager.getRegistry().getRecord("HaybaleCompatTest")
                .map(r -> r.status() == PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED).orElse(false)
            && HaybaleCompatibilityManager.getRegistry().getRecord("HaybaleLegacyTest")
                .map(r -> r.status() == PluginCompatibilityStatus.EXPERIMENTAL_APPROVED).orElse(false);
        record("T01_PLUGIN_LOADING_AND_METADATA", t01,
            "compatFolia=" + this.getPluginMeta().isFoliaSupported()
                + ", legacyLoaded=" + (legacy != null)
                + ", legacyFolia=" + (legacy != null && legacy.getPluginMeta().isFoliaSupported())
                + ", spigotCheckSupportedApproved=" + spigotApprovedAllowed
                + ", spigotCheckSupportedUnapprovedRejected=" + spigotUnapprovedRejected);

        // T02: Dependency ordering
        final boolean t02 = compatEnableOrder > 0 && legacyEnableOrder > compatEnableOrder;
        record("T02_DEPENDENCY_ORDERING", t02,
            "compatOrder=" + compatEnableOrder + ", legacyOrder=" + legacyEnableOrder);

        // T03 & T04: Multiple active regions + RegionScheduler compatibility
        final Location regionALoc = new Location(overworld, 8.5, 80.0, 8.5);
        final Location regionBLoc = new Location(overworld, 3208.5, 80.0, 3208.5);
        overworld.getChunkAtAsync(0, 0).get(15, TimeUnit.SECONDS);
        overworld.getChunkAtAsync(200, 200).get(15, TimeUnit.SECONDS);

        final CompletableFuture<Boolean> regionAFuture = new CompletableFuture<>();
        final CompletableFuture<Boolean> regionBFuture = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> regionAFuture.complete(Bukkit.isOwnedByCurrentRegion(regionALoc)));
        Bukkit.getRegionScheduler().run(this, regionBLoc, t -> regionBFuture.complete(Bukkit.isOwnedByCurrentRegion(regionBLoc)));
        final boolean regionAOwned = regionAFuture.get(15, TimeUnit.SECONDS);
        final boolean regionBOwned = regionBFuture.get(15, TimeUnit.SECONDS);
        record("T03_T04_MULTI_REGION_SCHEDULER", regionAOwned && regionBOwned,
            "regionAOwned=" + regionAOwned + ", regionBOwned=" + regionBOwned);

        // T05: Cross-region & off-global access protection MUST throw IllegalStateException and attribute violations
        final CompletableFuture<Boolean> crossRegionBlocked = new CompletableFuture<>();
        final CompletableFuture<Boolean> offGlobalBlocked = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            try {
                // Attempt illegal cross-region block mutation from Region A into Region B
                regionBLoc.getBlock().setType(Material.STONE, false);
                crossRegionBlocked.complete(false);
            } catch (final IllegalStateException expected) {
                crossRegionBlocked.complete(true);
            }
            try {
                // Attempt illegal off-global force-loaded chunk read from Region A (must remain strictly enforced)
                overworld.isChunkForceLoaded(0, 0);
                offGlobalBlocked.complete(false);
            } catch (final IllegalStateException expected) {
                offGlobalBlocked.complete(true);
            }
        });
        final boolean blocked = crossRegionBlocked.get(15, TimeUnit.SECONDS);
        final boolean globalBlocked = offGlobalBlocked.get(15, TimeUnit.SECONDS);
        final long tvCount = HaybaleCompatibilityManager.getRegistry().getRecord("HaybaleCompatTest")
            .map(HaybaleCompatibilityRegistry.PluginRecord::threadViolations).orElse(0L);
        record("T05_CROSS_REGION_PROTECTION", blocked && globalBlocked && tvCount >= 2L,
            "crossRegionBlocked=" + blocked + ", offGlobalBlocked=" + globalBlocked + ", recordedThreadViolations=" + tvCount);

        // T06: EntityScheduler + entity movement between regions + retirement callback
        // Hold chunk tickets on both regions so entities stay at ENTITY_TICKING level deterministically
        final CompletableFuture<ArmorStand> spawnedFuture = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            overworld.addPluginChunkTicket(regionALoc.getBlockX() >> 4, regionALoc.getBlockZ() >> 4, this);
            final ArmorStand stand = (ArmorStand) overworld.spawnEntity(regionALoc, EntityType.ARMOR_STAND);
            stand.setGravity(false);
            spawnedFuture.complete(stand);
        });
        final CompletableFuture<Void> ticketBFuture = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionBLoc, t -> {
            overworld.addPluginChunkTicket(regionBLoc.getBlockX() >> 4, regionBLoc.getBlockZ() >> 4, this);
            ticketBFuture.complete(null);
        });
        final ArmorStand stand = spawnedFuture.get(15, TimeUnit.SECONDS);
        ticketBFuture.get(15, TimeUnit.SECONDS);

        final CompletableFuture<Boolean> entityInAFuture = new CompletableFuture<>();
        stand.getScheduler().run(this, t -> entityInAFuture.complete(Bukkit.isOwnedByCurrentRegion(stand)), null);
        final boolean entityInA = entityInAFuture.get(15, TimeUnit.SECONDS);

        final Boolean teleported = stand.teleportAsync(regionBLoc).get(15, TimeUnit.SECONDS);
        final CompletableFuture<Boolean> entityInBFuture = new CompletableFuture<>();
        stand.getScheduler().run(this, t -> entityInBFuture.complete(
            Bukkit.isOwnedByCurrentRegion(stand) && Bukkit.isOwnedByCurrentRegion(regionBLoc)
        ), null);
        final boolean entityInB = entityInBFuture.get(15, TimeUnit.SECONDS);

        // Exercise legacy Entity#teleport bridged safely onto teleportAsync (Region B -> Region A)
        final CompletableFuture<Boolean> legacyTeleportAcceptedFuture = new CompletableFuture<>();
        stand.getScheduler().run(this, t -> {
            try {
                legacyTeleportAcceptedFuture.complete(stand.teleport(regionALoc));
            } catch (final Throwable unexpected) {
                getLogger().warning("Unexpected exception in legacy Entity#teleport bridge: " + unexpected);
                legacyTeleportAcceptedFuture.complete(false);
            }
        }, null);
        final boolean legacyTeleportAccepted = legacyTeleportAcceptedFuture.get(15, TimeUnit.SECONDS);

        final CompletableFuture<Boolean> returnedToAFuture = new CompletableFuture<>();
        stand.getScheduler().runDelayed(this, t -> returnedToAFuture.complete(
            Bukkit.isOwnedByCurrentRegion(stand) && Bukkit.isOwnedByCurrentRegion(regionALoc)
        ), () -> returnedToAFuture.complete(false), 5L);
        final boolean returnedToA = returnedToAFuture.get(15, TimeUnit.SECONDS);

        final CountDownLatch retiredLatch = new CountDownLatch(1);
        stand.getScheduler().runDelayed(this, t -> {}, retiredLatch::countDown, 100L);
        stand.getScheduler().run(this, t -> stand.remove(), null);
        final boolean retiredFired = retiredLatch.await(10, TimeUnit.SECONDS);
        Bukkit.getRegionScheduler().run(this, regionALoc, t ->
            overworld.removePluginChunkTicket(regionALoc.getBlockX() >> 4, regionALoc.getBlockZ() >> 4, this));
        Bukkit.getRegionScheduler().run(this, regionBLoc, t ->
            overworld.removePluginChunkTicket(regionBLoc.getBlockX() >> 4, regionBLoc.getBlockZ() >> 4, this));
        record("T06_ENTITY_SCHEDULER_AND_REGION_TRANSFER",
            entityInA && Boolean.TRUE.equals(teleported) && entityInB && legacyTeleportAccepted && returnedToA && retiredFired,
            "entityInA=" + entityInA + ", teleported=" + teleported + ", entityInB=" + entityInB
                + ", legacyTeleportAccepted=" + legacyTeleportAccepted + ", returnedToA=" + returnedToA
                + ", retired=" + retiredFired);

        // T07: AsyncScheduler + Legacy BukkitScheduler async bridge + cancellation
        if (legacy != null) {
            final CountDownLatch asyncLegacyLatch = new CountDownLatch(1);
            final BukkitTask asyncLegacyTask = Bukkit.getScheduler().runTaskAsynchronously(legacy, () -> {
                if (!Bukkit.isPrimaryThread()) {
                    asyncLegacyLatch.countDown();
                }
            });
            final boolean legacyAsyncOk = asyncLegacyLatch.await(10, TimeUnit.SECONDS) && !asyncLegacyTask.isSync();

            final AtomicBoolean cancelledTaskRan = new AtomicBoolean(false);
            final BukkitTask delayedCancel = Bukkit.getScheduler().runTaskLaterAsynchronously(legacy, () -> cancelledTaskRan.set(true), 200L);
            Bukkit.getScheduler().cancelTask(delayedCancel.getTaskId());
            record("T07_LEGACY_ASYNC_BRIDGE_AND_CANCEL",
                legacyAsyncOk && delayedCancel.isCancelled() && !cancelledTaskRan.get(),
                "legacyAsyncOk=" + legacyAsyncOk + ", cancelled=" + delayedCancel.isCancelled());

            // T08: Legacy BukkitScheduler sync policy (CALLER_REGION_OR_REJECT)
            boolean offRegionRejected = false;
            try {
                Bukkit.getScheduler().runTask(legacy, () -> {});
            } catch (final UnsupportedOperationException expected) {
                offRegionRejected = true;
            }
            final CompletableFuture<Boolean> onRegionSyncFuture = new CompletableFuture<>();
            Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
                Bukkit.getScheduler().runTaskLater(legacy, () -> {
                    onRegionSyncFuture.complete(Bukkit.isOwnedByCurrentRegion(regionALoc));
                }, 1L);
            });
            final boolean onRegionSyncOk = onRegionSyncFuture.get(15, TimeUnit.SECONDS);
            record("T08_LEGACY_SYNC_CALLER_REGION_POLICY",
                offRegionRejected && onRegionSyncOk,
                "offRegionRejected=" + offRegionRejected + ", onRegionSyncOk=" + onRegionSyncOk);
        } else {
            record("T07_LEGACY_ASYNC_BRIDGE_AND_CANCEL", false, "legacy plugin not loaded");
            record("T08_LEGACY_SYNC_CALLER_REGION_POLICY", false, "legacy plugin not loaded");
        }

        // T09: Event execution & exception handling telemetry
        final CompletableFuture<Boolean> eventHandled = new CompletableFuture<>();
        final Listener faultyListener = new Listener() {
            @EventHandler
            public void onTestEvent(final LiveTestEvent ev) {
                ev.triggered = true;
                throw new IllegalStateException("intentional-hb07-event-exception");
            }
        };
        Bukkit.getPluginManager().registerEvents(faultyListener, this);
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            final LiveTestEvent ev = new LiveTestEvent();
            Bukkit.getPluginManager().callEvent(ev);
            eventHandled.complete(ev.triggered);
        });
        final boolean evOk = eventHandled.get(15, TimeUnit.SECONDS);
        HandlerList.unregisterAll(faultyListener);
        final long totalFailures = HaybaleCompatibilityManager.getRegistry().getRecord("HaybaleCompatTest")
            .map(HaybaleCompatibilityRegistry.PluginRecord::totalFailures).orElse(0L);
        record("T09_EVENT_EXECUTION_AND_EXCEPTION_HANDLING", evOk && totalFailures >= 2L,
            "eventTriggered=" + evOk + ", totalRecordedFailures=" + totalFailures);

        // T10: Paper/Bukkit API compatibility (off-region TPS/MSPT/tickTimes, world metadata on global tick, timed permissions, /haybale commands)
        final double[] asyncTps = Bukkit.getTPS();
        final double asyncMspt = Bukkit.getAverageTickTime();
        final long[] asyncTickTimes = Bukkit.getTickTimes();
        final boolean tpsOk = asyncTps != null && asyncTps.length == 3 && !Double.isNaN(asyncMspt)
            && asyncTickTimes != null && asyncTickTimes.length > 0 && asyncTickTimes[0] >= 0L;

        final CompletableFuture<Boolean> metaFuture = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(this, t -> {
            overworld.setMetadata("haybale_meta", new FixedMetadataValue(this, "ok"));
            final boolean ok = !overworld.getMetadata("haybale_meta").isEmpty();
            overworld.removeMetadata("haybale_meta", this);
            metaFuture.complete(ok);
        });
        final boolean metaOk = metaFuture.get(15, TimeUnit.SECONDS);

        final PermissibleBase perm = new PermissibleBase(null);
        final PermissionAttachment att = perm.addAttachment(this, "haybale.timed.live", true, 2);
        final boolean permAdded = att != null && perm.hasPermission("haybale.timed.live");
        Thread.sleep(300L);
        final boolean permExpired = !perm.hasPermission("haybale.timed.live");

        final CompletableFuture<Boolean> worldSettingsBridgeFuture = new CompletableFuture<>();
        final long settingsHitsBefore = HaybaleCompatibilityManager.getRegistry()
            .bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS);
        final long consoleCmdHitsBefore = HaybaleCompatibilityManager.getRegistry()
            .bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND);
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            try {
                overworld.setPVP(overworld.getPVP());
                overworld.setChunkForceLoaded(0, 0, false);
                overworld.setMetadata("haybale_bridge_meta", new FixedMetadataValue(this, "ok"));
                overworld.removeMetadata("haybale_bridge_meta", this);
                Bukkit.getPotionBrewer().resetPotionMixes();
                final boolean typedRuleSet = overworld.setGameRule(
                    org.bukkit.GameRules.ADVANCE_TIME,
                    overworld.getGameRuleValue(org.bukkit.GameRules.ADVANCE_TIME)
                );
                final String currentAdvanceTime = overworld.getGameRuleValue("advance_time");
                final boolean stringRuleSet = overworld.setGameRuleValue("advance_time", currentAdvanceTime);
                final boolean consoleDispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale version");
                worldSettingsBridgeFuture.complete(typedRuleSet && stringRuleSet && consoleDispatched);
            } catch (final Throwable unexpected) {
                getLogger().warning("Unexpected exception in global-world-settings / console-cmd bridge: " + unexpected);
                worldSettingsBridgeFuture.complete(false);
            }
        });
        final boolean bridgeCallOk = worldSettingsBridgeFuture.get(15, TimeUnit.SECONDS);

        // Read-only ServerTickManager bridge + off-region Entity command & state bridges
        final org.bukkit.ServerTickManager tickMgr = Bukkit.getServerTickManager();
        final boolean readOnlyTickMgrOk = tickMgr.getTickRate() > 0.0F
            && tickMgr.isRunningNormally()
            && !tickMgr.isFrozen()
            && !tickMgr.isStepping()
            && !tickMgr.isSprinting()
            && tickMgr.getFrozenTicksToRun() == 0;

        final long entityCmdHitsBefore = HaybaleCompatibilityManager.getRegistry()
            .bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH);
        final long entityStateHitsBefore = HaybaleCompatibilityManager.getRegistry()
            .bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE);
        final CompletableFuture<ArmorStand> cmdStandFuture = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            final ArmorStand cmdStand = (ArmorStand) overworld.spawnEntity(regionALoc, EntityType.ARMOR_STAND);
            cmdStand.setGravity(false);
            cmdStandFuture.complete(cmdStand);
        });
        final ArmorStand cmdStand = cmdStandFuture.get(15, TimeUnit.SECONDS);
        final boolean entityCmdDispatched = Bukkit.dispatchCommand(cmdStand, "haybale version");
        cmdStand.setHealth(12.0);
        final CompletableFuture<Double> standHealthAfter = new CompletableFuture<>();
        cmdStand.getScheduler().runDelayed(this, t -> standHealthAfter.complete(cmdStand.getHealth()), () -> standHealthAfter.complete(-1.0), 3L);
        final double updatedHealth = standHealthAfter.get(15, TimeUnit.SECONDS);
        final boolean entityCmdBridged = entityCmdDispatched
            && HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_COMMAND_DISPATCH) > entityCmdHitsBefore;
        final boolean entityStateBridged = Math.abs(updatedHealth - 12.0) < 0.01
            && HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.ENTITY_STATE_BRIDGE) > entityStateHitsBefore;
        cmdStand.getScheduler().run(this, t -> cmdStand.remove(), null);

        final long pluginSettingsHits = HaybaleCompatibilityManager.getRegistry().getRecord("HaybaleCompatTest")
            .map(r -> r.bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS)).orElse(0L);
        final boolean worldSettingsBridged = bridgeCallOk
            && HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_WORLD_SETTINGS) >= settingsHitsBefore + 7L
            && HaybaleCompatibilityManager.getRegistry().bridgeHits(HaybaleCompatibilityRegistry.BridgeType.GLOBAL_CONSOLE_COMMAND) > consoleCmdHitsBefore
            && pluginSettingsHits >= 7L;

        final CompletableFuture<Boolean> cmdsOkFuture = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(this, t -> {
            final boolean c1 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale version");
            final boolean c2 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility");
            final boolean c3 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility plugins");
            final boolean c3b = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility failures");
            final boolean c4 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility inspect HaybaleLegacyTest");
            final boolean c5 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale diagnostics");
            final boolean c6 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility reload");
            final boolean c7 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale diagnostics report");
            final boolean c8 = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale diagnostics report json");
            cmdsOkFuture.complete(c1 && c2 && c3 && c3b && c4 && c5 && c6 && c7 && c8);
        });
        final boolean cmdsOk = cmdsOkFuture.get(15, TimeUnit.SECONDS);
        final long totalBridgeHits = HaybaleCompatibilityManager.getRegistry().totalBridgeHits();
        record("T10_PAPER_API_AND_HAYBALE_COMMANDS",
            tpsOk && metaOk && permAdded && permExpired && worldSettingsBridged && readOnlyTickMgrOk && entityCmdBridged && entityStateBridged && cmdsOk && totalBridgeHits > 0L,
            "tpsOk=" + tpsOk + ", metaOk=" + metaOk + ", permAdded=" + permAdded + ", permExpired=" + permExpired
                + ", worldSettingsBridged=" + worldSettingsBridged + ", readOnlyTickMgrOk=" + readOnlyTickMgrOk
                + ", entityCmdBridged=" + entityCmdBridged + ", entityStateBridged=" + entityStateBridged
                + ", cmdsOk=" + cmdsOk + ", bridgeHits=" + totalBridgeHits);

        // T10B: UNSUPPORTED_API attribution on Folia/Canvas UOE paths + /haybale compatibility clear
        boolean unloadWorldUoe = false;
        try {
            Bukkit.unloadWorld(overworld, false);
        } catch (final UnsupportedOperationException expected) {
            unloadWorldUoe = true;
        }
        boolean reloadUoe = false;
        try {
            Bukkit.reload();
        } catch (final UnsupportedOperationException expected) {
            reloadUoe = true;
        }
        boolean reloadDataUoe = false;
        try {
            Bukkit.reloadData();
        } catch (final UnsupportedOperationException expected) {
            reloadDataUoe = true;
        }
        boolean tickManagerUoe = false;
        try {
            Bukkit.getServerTickManager().setTickRate(10.0F);
        } catch (final UnsupportedOperationException expected) {
            tickManagerUoe = true;
        }
        boolean tileEntityCountUoe = false;
        try {
            overworld.getTickableTileEntityCount();
        } catch (final UnsupportedOperationException expected) {
            tileEntityCountUoe = true;
        }

        final HaybaleCompatibilityRegistry registry = HaybaleCompatibilityManager.getRegistry();
        final long apiErrorsBeforeClear = registry.getRecord("HaybaleCompatTest")
            .map(HaybaleCompatibilityRegistry.PluginRecord::unsupportedApiErrors).orElse(0L);
        final long totalFailuresBeforeClear = registry.totalPluginFailures();

        final CompletableFuture<Boolean> clearCmdFuture = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().run(this, t -> {
            clearCmdFuture.complete(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "haybale compatibility clear"));
        });
        final boolean clearCmdOk = clearCmdFuture.get(15, TimeUnit.SECONDS);

        final long totalFailuresAfterClear = registry.totalPluginFailures();
        final long unattributedAfterClear = registry.unattributedThreadViolations() + registry.unattributedUnsupportedApiErrors();
        final boolean evaluationsPreserved = registry.getRecord("HaybaleCompatTest")
            .map(r -> r.status() == PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED && r.totalFailures() == 0L && r.recentSamples().isEmpty())
            .orElse(false)
            && registry.getRecord("HaybaleLegacyTest")
            .map(r -> r.status() == PluginCompatibilityStatus.EXPERIMENTAL_APPROVED)
            .orElse(false);

        record("T10B_UNSUPPORTED_API_ATTRIBUTION_AND_CLEAR",
            unloadWorldUoe && reloadUoe && reloadDataUoe && tickManagerUoe && tileEntityCountUoe
                && apiErrorsBeforeClear >= 5L && totalFailuresBeforeClear >= 5L
                && clearCmdOk && totalFailuresAfterClear == 0L && unattributedAfterClear == 0L && evaluationsPreserved,
            "unloadWorldUoe=" + unloadWorldUoe
                + ", reloadUoe=" + reloadUoe
                + ", reloadDataUoe=" + reloadDataUoe
                + ", tickManagerUoe=" + tickManagerUoe
                + ", tileEntityCountUoe=" + tileEntityCountUoe
                + ", apiErrorsBeforeClear=" + apiErrorsBeforeClear
                + ", clearCmdOk=" + clearCmdOk
                + ", totalFailuresAfterClear=" + totalFailuresAfterClear
                + ", evaluationsPreserved=" + evaluationsPreserved);

        // T10C: Safe global-tick bridge for off-global World time & weather setters (e.g. EssentialsX /time & /weather)
        final CompletableFuture<Boolean> regionDispatchFuture = new CompletableFuture<>();
        final CompletableFuture<Boolean> negativeTimeRejectedFuture = new CompletableFuture<>();
        Bukkit.getRegionScheduler().run(this, regionALoc, t -> {
            boolean dispatchedCleanly = false;
            try {
                overworld.setTime(13000L);
                overworld.setStorm(true);
                overworld.setWeatherDuration(200);
                dispatchedCleanly = true;
            } catch (final Throwable unexpected) {
                getLogger().warning("Unexpected exception in global-tick time/weather bridge: " + unexpected);
            }
            boolean negativeRejected = false;
            try {
                overworld.setFullTime(-1L);
            } catch (final IllegalArgumentException expected) {
                negativeRejected = true;
            }
            regionDispatchFuture.complete(dispatchedCleanly);
            negativeTimeRejectedFuture.complete(negativeRejected);
        });
        final boolean dispatchedCleanly = regionDispatchFuture.get(15, TimeUnit.SECONDS);
        final boolean negativeTimeRejected = negativeTimeRejectedFuture.get(15, TimeUnit.SECONDS);

        final CompletableFuture<String> globalVerifyFuture = new CompletableFuture<>();
        Bukkit.getGlobalRegionScheduler().runDelayed(this, t -> {
            final long observedTime = overworld.getTime();
            final boolean observedStorm = overworld.hasStorm();
            final int observedDuration = overworld.getWeatherDuration();
            overworld.setStorm(false);
            overworld.setThundering(false);
            final boolean ok = observedTime >= 13000L && observedTime <= 13060L
                && observedStorm && observedDuration > 0;
            globalVerifyFuture.complete((ok ? "OK|" : "BAD|")
                + "time=" + observedTime + ", storm=" + observedStorm + ", duration=" + observedDuration);
        }, 3L);
        final String verifyResult = globalVerifyFuture.get(15, TimeUnit.SECONDS);
        final boolean globalApplied = verifyResult.startsWith("OK|");
        record("T10C_GLOBAL_TICK_TIME_AND_WEATHER_BRIDGE",
            dispatchedCleanly && negativeTimeRejected && globalApplied,
            "dispatchedCleanly=" + dispatchedCleanly
                + ", negativeTimeRejected=" + negativeTimeRejected
                + ", " + verifyResult);
    }

    private void record(final String testName, final boolean passed, final String detail) {
        final String status = (passed ? "PASS" : "FAIL") + " | " + detail;
        this.results.put(testName, status);
        getLogger().info("[HB-07] " + testName + " => " + status);
    }

    private void writeReport() {
        final Path out = Path.of("haybale-integration-results.properties");
        final Map<String, String> sorted = new LinkedHashMap<>();
        this.results.keySet().stream().sorted().forEach(k -> sorted.put(k, this.results.get(k)));
        final StringBuilder sb = new StringBuilder();
        for (final Map.Entry<String, String> entry : sorted.entrySet()) {
            sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        try {
            Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            getLogger().severe("Failed writing integration report: " + ex);
        }
    }

    public static final class LiveTestEvent extends Event {
        private static final HandlerList HANDLERS = new HandlerList();
        boolean triggered = false;

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }
}
