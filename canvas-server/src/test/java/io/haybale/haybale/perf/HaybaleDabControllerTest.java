package io.haybale.haybale.perf;

import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybaleDabControllerTest {

    @Test
    void testDistancePriorityCurve() {
        final HaybaleDabController.DabConfig defaults = HaybaleDabController.DabConfig.defaults();

        assertEquals(1, HaybaleDabController.computePriority(0.0, defaults));
        assertEquals(1, HaybaleDabController.computePriority(12.0 * 12.0, defaults));
        assertEquals(1, HaybaleDabController.computePriority(16.0 * 16.0, defaults));
        assertEquals(2, HaybaleDabController.computePriority(24.0 * 24.0, defaults));
        assertEquals(4, HaybaleDabController.computePriority(32.0 * 32.0, defaults));
        assertEquals(9, HaybaleDabController.computePriority(48.0 * 48.0, defaults));
        assertEquals(16, HaybaleDabController.computePriority(64.0 * 64.0, defaults));
        assertEquals(20, HaybaleDabController.computePriority(128.0 * 128.0, defaults));
        // Guard against int overflow at huge distances
        assertEquals(20, HaybaleDabController.computePriority(100_000.0 * 100_000.0, defaults));
    }

    @Test
    void testDisabledConfigAlwaysReturnsFullRate() {
        final HaybaleDabController.DabConfig disabled = HaybaleDabController.DabConfig.disabled();
        assertEquals(1, HaybaleDabController.computePriority(64.0 * 64.0, disabled));
    }

    @Test
    void testBlacklistNormalizationAndBoundsValidation() {
        final HaybaleDabController.DabConfig config = new HaybaleDabController.DabConfig(
            true,
            16,
            15,
            8,
            Set.of("minecraft:Villager", " IRON_GOLEM ", "")
        );
        assertTrue(config.blacklistedEntities().contains("villager"));
        assertTrue(config.blacklistedEntities().contains("iron_golem"));
        assertEquals(2, config.blacklistedEntities().size());

        assertThrows(IllegalArgumentException.class, () -> new HaybaleDabController.DabConfig(true, 0, 20, 8, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new HaybaleDabController.DabConfig(true, 12, 0, 8, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new HaybaleDabController.DabConfig(true, 12, 101, 8, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new HaybaleDabController.DabConfig(true, 12, 20, 0, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new HaybaleDabController.DabConfig(true, 12, 20, 17, Set.of()));
    }

    @Test
    void testHaybaleYamlPerformanceDabParsing(@TempDir final Path tempDir) throws Exception {
        final Path configPath = tempDir.resolve("haybale.yml");
        final HaybaleCompatibilityConfig created = HaybaleCompatibilityConfig.loadOrCreate(configPath);
        assertTrue(created.dab().enabled());
        assertEquals(12, created.dab().startDistance());
        assertEquals(20, created.dab().maxTickFreq());
        assertEquals(8, created.dab().activationDistMod());
        assertTrue(created.dab().blacklistedEntities().isEmpty());

        final String yamlText = Files.readString(configPath);
        assertTrue(yamlText.contains("performance:"), "Expected performance section in default haybale.yml");
        assertTrue(yamlText.contains("start-distance: 12"), "Expected DAB defaults in default haybale.yml");

        // Partial YAML with only performance.dab should still load cleanly
        final Path customPath = tempDir.resolve("custom.yml");
        Files.writeString(customPath, """
            performance:
              dab:
                enabled: false
                start-distance: 16
                max-tick-freq: 10
                activation-dist-mod: 7
                blacklisted-entities:
                  - minecraft:villager
                  - warden
            """);
        final HaybaleCompatibilityConfig loaded = HaybaleCompatibilityConfig.load(customPath);
        assertTrue(loaded.enabled(), "Compatibility defaults should still apply when omitted");
        assertFalse(loaded.dab().enabled());
        assertEquals(16, loaded.dab().startDistance());
        assertEquals(10, loaded.dab().maxTickFreq());
        assertEquals(7, loaded.dab().activationDistMod());
        assertEquals(Set.of("villager", "warden"), loaded.dab().blacklistedEntities());
    }
}
