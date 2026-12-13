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
        assertTrue(plain.contains("Canvas / Folia"), () -> "Expected upstream attribution in version output: " + plain);

        final HaybaleVersionFetcher fetcher = new HaybaleVersionFetcher();
        assertNotNull(fetcher.getFullOutMessage());
        assertTrue(PlainTextComponentSerializer.plainText().serialize(fetcher.getVersionMessage()).contains("Haybale"));
    }

    @Test
    void testHaybaleCommandsRegistration() {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        HaybaleCommands.INSTANCE.build(dispatcher, null);

        final CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("haybale");
        assertNotNull(root, "Expected /haybale root command to be registered");
        assertNotNull(root.getChild("version"), "Expected /haybale version subcommand to be registered");
    }
}
