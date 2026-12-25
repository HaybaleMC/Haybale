package io.haybale.haybale;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.ServerBuildInfo;
import io.papermc.paper.ServerBuildInfoImpl;
import io.haybale.haybale.commands.HaybaleCommands;
import io.haybale.haybale.version.HaybaleVersionFetcher;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleBrandingTest {

    @BeforeAll
    static void detectVersion() {
        SharedConstants.tryDetectVersion();
    }

    @Test
    void testBrandIdConstantAndCompatibility() {
        assertEquals(Key.key("peyaj", "haybale"), ServerBuildInfo.BRAND_HAYBALE_ID);

        final ServerBuildInfoImpl buildInfo = new ServerBuildInfoImpl();
        assertEquals(ServerBuildInfo.BRAND_HAYBALE_ID, buildInfo.brandId());
        assertEquals("Haybale", buildInfo.brandName());

        assertTrue(buildInfo.isBrandCompatible(ServerBuildInfo.BRAND_HAYBALE_ID));
        assertTrue(buildInfo.isBrandCompatible(ServerBuildInfo.BRAND_CANVAS_ID));
        assertTrue(buildInfo.isBrandCompatible(ServerBuildInfo.BRAND_FOLIA_ID));
        assertTrue(buildInfo.isBrandCompatible(ServerBuildInfo.BRAND_PAPER_ID));
        assertFalse(buildInfo.isBrandCompatible(Key.key("example", "other")));
    }

    @Test
    void testVersionFetcherOutput() {
        final ServerBuildInfoImpl buildInfo = new ServerBuildInfoImpl(
            ServerBuildInfo.BRAND_HAYBALE_ID,
            "Haybale",
            "26.3",
            "26.3",
            OptionalInt.of(42),
            Instant.EPOCH,
            Optional.of("main"),
            Optional.of("abc1234"),
            Optional.of("Haybale"),
            Optional.of("https://github.com/HaybaleMC/Haybale"),
            "[]"
        );

        final Component full = HaybaleVersionFetcher.buildVersionComponent(buildInfo);
        final String plain = PlainTextComponentSerializer.plainText().serialize(full);

        assertTrue(plain.contains("Haybale"), () -> "Expected Haybale in version output: " + plain);
        assertTrue(plain.contains("MC 26.3"), () -> "Expected MC 26.3 in version output: " + plain);
        assertTrue(plain.contains("#42"), () -> "Expected build number in version output: " + plain);
        assertTrue(plain.contains("abc1234"), () -> "Expected commit hash in version output: " + plain);
        assertFalse(plain.contains("Canvas (GPL-3.0)"), () -> "Expected clean version line without inline foundation label: " + plain);

        final String processorName = HaybaleVersionFetcher.getProcessorName();
        final int cpuCount = Runtime.getRuntime().availableProcessors();
        if (processorName != null) {
            assertTrue(plain.contains("CPU " + processorName + " (" + cpuCount + ")"),
                () -> "Expected processor model and CPU count in version output: " + plain);
        } else {
            assertTrue(plain.contains("CPUs " + cpuCount),
                () -> "Expected fallback CPU count in version output: " + plain);
        }

        final HaybaleVersionFetcher fetcher = new HaybaleVersionFetcher();
        assertNotNull(fetcher.getFullOutMessage());
        assertTrue(PlainTextComponentSerializer.plainText().serialize(fetcher.getVersionMessage()).contains("Haybale"));
    }

    @Test
    void testReleaseUpdateParserAndVersionBannerRendering() {
        final String releasesJson = """
            [
              {"tag_name": "v26.3-9", "draft": true},
              {"tag_name": "v26.4-1", "draft": false},
              {"tag_name": "v26.3-7", "draft": false},
              {"tag_name": "v26.3-4", "draft": false},
              {"tag_name": "v26.3-beta", "draft": false}
            ]
            """;

        final HaybaleVersionFetcher.UpdateStatus behind = HaybaleVersionFetcher.parseReleasesJson(releasesJson, "26.3", 4);
        assertEquals(HaybaleVersionFetcher.UpdateState.BEHIND, behind.state());
        assertEquals(3, behind.distance());
        assertEquals("v26.3-7", behind.latestTag());

        final HaybaleVersionFetcher.UpdateStatus upToDate = HaybaleVersionFetcher.parseReleasesJson(releasesJson, "26.3", 7);
        assertEquals(HaybaleVersionFetcher.UpdateState.UP_TO_DATE, upToDate.state());
        assertEquals(0, upToDate.distance());

        final HaybaleVersionFetcher.UpdateStatus invalid = HaybaleVersionFetcher.parseReleasesJson("{not-an-array}", "26.3", 4);
        assertEquals(HaybaleVersionFetcher.UpdateState.UNAVAILABLE, invalid.state());

        final ServerBuildInfoImpl buildInfo = new ServerBuildInfoImpl(
            ServerBuildInfo.BRAND_HAYBALE_ID,
            "Haybale",
            "26.3",
            "26.3",
            OptionalInt.of(4),
            Instant.EPOCH,
            Optional.of("main"),
            Optional.of("abc1234"),
            Optional.of("Haybale"),
            Optional.of("https://github.com/HaybaleMC/Haybale"),
            "[]"
        );

        final String behindText = PlainTextComponentSerializer.plainText().serialize(
            HaybaleVersionFetcher.buildVersionComponent(buildInfo, behind)
        );
        assertTrue(behindText.contains("3 builds behind"), behindText);

        final String latestText = PlainTextComponentSerializer.plainText().serialize(
            HaybaleVersionFetcher.buildVersionComponent(buildInfo, upToDate)
        );
        assertTrue(latestText.contains("Up to date"), latestText);

        final ServerBuildInfoImpl prereleaseInfo = new ServerBuildInfoImpl(
            ServerBuildInfo.BRAND_HAYBALE_ID,
            "Haybale",
            "26.3",
            "26.3",
            OptionalInt.empty(),
            Instant.EPOCH,
            Optional.of("v26.3-alpha.1"),
            Optional.of("42cde3b"),
            Optional.of("Haybale"),
            Optional.of("https://github.com/HaybaleMC/Haybale"),
            "[]"
        );
        final String prereleaseText = PlainTextComponentSerializer.plainText().serialize(
            HaybaleVersionFetcher.buildVersionComponent(prereleaseInfo)
        );
        assertTrue(prereleaseText.contains("v26.3-alpha.1 [42cde3b]"), prereleaseText);
        assertFalse(prereleaseText.contains("-DEV"), prereleaseText);
    }

    @Test
    void testLinuxProcCpuInfoFallbackParser(@org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir) throws Exception {
        final java.nio.file.Path x86 = tempDir.resolve("cpuinfo-x86");
        java.nio.file.Files.writeString(x86, "processor\t: 0\nmodel name\t: AMD EPYC 7763   64-Core Processor\n");
        assertEquals("AMD EPYC 7763 64-Core Processor", HaybaleVersionFetcher.readLinuxProcCpuInfo(x86));

        final java.nio.file.Path arm = tempDir.resolve("cpuinfo-arm");
        java.nio.file.Files.writeString(arm, "Hardware\t: Raspberry Pi 5\n");
        assertEquals("Raspberry Pi 5", HaybaleVersionFetcher.readLinuxProcCpuInfo(arm));

        assertEquals(null, HaybaleVersionFetcher.readLinuxProcCpuInfo(tempDir.resolve("missing")));
    }

    @Test
    void testHaybaleCommandsRegistration() {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        HaybaleCommands.INSTANCE.build(dispatcher, null);

        final CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("haybale");
        assertNotNull(root, "Expected /haybale root command to be registered");
        assertNotNull(root.getChild("version"), "Expected /haybale version subcommand to be registered");
    }

    @Test
    void testSafeCanvasPerformanceDefaults() {
        final var chunkSystem = new io.canvasmc.canvas.GlobalConfiguration.ChunkSystem();
        assertEquals(io.canvasmc.canvas.GlobalConfiguration.ChunkSystem.FluidPostProcessingMode.FILTERED, chunkSystem.fluidPostProcessingAlgorithm);
        assertFalse(chunkSystem.optimizeTreasureMapLocating);

        final var networking = new io.canvasmc.canvas.GlobalConfiguration.Networking();
        assertTrue(networking.stripLoreFromEntityItems);
        assertTrue(networking.alternativePlayerListTick);
        assertTrue(networking.purpurAlternativeKeepalive);
        assertFalse(networking.filterVelocityPacket);

        final var itemEntities = new io.canvasmc.canvas.WorldConfig.Entities.ItemEntities();
        assertTrue(itemEntities.itemEntitiesWaitTwoSecondsForMergeCheckAlways);

        final var villagers = new io.canvasmc.canvas.WorldConfig.Entities.Villagers();
        assertFalse(villagers.villagerAcquirePoiTasksLoadChunks);
        assertFalse(villagers.reduceJobSitePoiSearchRange);
        assertFalse(villagers.reduceHomePoiSearchRange);
        assertFalse(villagers.reduceMeetingPointPoiSearchRange);

        final var particles = new io.canvasmc.canvas.WorldConfig.Visuals.Particles();
        assertTrue(particles.disableSprintParticles);
        assertTrue(particles.disableWaterSplashParticles);
        assertTrue(particles.disableDeathParticles);
        assertFalse(particles.disableBubbleColumnParticles);
        assertFalse(particles.disableFallParticles);
        assertFalse(particles.disableNewCombatParticles);
    }
}
