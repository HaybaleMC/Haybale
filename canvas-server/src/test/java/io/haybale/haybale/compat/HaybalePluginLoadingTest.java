package io.haybale.haybale.compat;

import io.papermc.paper.plugin.entrypoint.Entrypoint;
import io.papermc.paper.plugin.entrypoint.EntrypointHandler;
import io.papermc.paper.plugin.entrypoint.dependency.MetaDependencyTree;
import io.papermc.paper.plugin.entrypoint.dependency.SimpleMetaDependencyTree;
import io.papermc.paper.plugin.entrypoint.strategy.ProviderConfiguration;
import io.papermc.paper.plugin.entrypoint.strategy.modern.ModernPluginLoadingStrategy;
import io.papermc.paper.plugin.provider.PluginProvider;
import io.papermc.paper.plugin.provider.entrypoint.DependencyContext;
import io.papermc.paper.plugin.provider.type.PluginFileType;
import io.papermc.paper.plugin.provider.type.paper.PaperPluginParent;
import io.papermc.paper.plugin.provider.type.spigot.SpigotPluginProvider;
import com.google.common.graph.GraphBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.bukkit.plugin.InvalidDescriptionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Haybale")
class HaybalePluginLoadingTest {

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
    void testSpigotMarkedAndUnmarkedInStrictMode(@TempDir final Path tempDir) throws Exception {
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
        final Path foliaJar = createPluginJar(tempDir, "folia-marked.jar", "plugin.yml", """
            name: FoliaMarked
            version: 1.0.0
            main: com.example.FoliaMarked
            api-version: '1.21'
            folia-supported: true
            """);
        final Path canvasJar = createPluginJar(tempDir, "canvas-marked.jar", "plugin.yml", """
            name: CanvasMarked
            version: 1.0.0
            main: com.example.CanvasMarked
            api-version: '1.21'
            canvas-supported: true
            """);
        final Path unmarkedJar = createPluginJar(tempDir, "unmarked.jar", "plugin.yml", """
            name: LegacyUnmarked
            version: 1.0.0
            main: com.example.LegacyUnmarked
            api-version: '1.21'
            """);

        final CapturingEntrypointHandler handler = new CapturingEntrypointHandler();

        try (final JarFile jf = new JarFile(foliaJar.toFile())) {
            final SpigotPluginProvider provider = PluginFileType.SPIGOT.register(handler, jf, foliaJar);
            assertTrue(provider.getMeta().isFoliaSupported());
        }
        try (final JarFile jf = new JarFile(canvasJar.toFile())) {
            final SpigotPluginProvider provider = PluginFileType.SPIGOT.register(handler, jf, canvasJar);
            assertTrue(provider.getMeta().isFoliaSupported());
        }
        try (final JarFile jf = new JarFile(unmarkedJar.toFile())) {
            assertThrows(RuntimeException.class, () -> PluginFileType.SPIGOT.register(handler, jf, unmarkedJar));
        }

        assertEquals(2, handler.pluginProviders.size());
        assertEquals(
            PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED,
            HaybaleCompatibilityManager.getRegistry().getRecord("FoliaMarked").orElseThrow().status()
        );
        assertEquals(
            PluginCompatibilityStatus.DECLARED_FOLIA_SUPPORTED,
            HaybaleCompatibilityManager.getRegistry().getRecord("CanvasMarked").orElseThrow().status()
        );
        final HaybaleCompatibilityRegistry.PluginRecord rejected = HaybaleCompatibilityManager.getRegistry().getRecord("LegacyUnmarked").orElseThrow();
        assertEquals(PluginCompatibilityStatus.REJECTED_UNMARKED, rejected.status());
        assertFalse(rejected.allowedToLoad());
        assertFalse(rejected.declaredFoliaSupported());
    }

    @Test
    void testExperimentalApprovedUnmarkedPreservesMetadataHonestyForSpigotAndPaper(@TempDir final Path tempDir) throws Exception {
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("ApprovedSpigot", "ApprovedPaper"),
            Set.of(),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        ));

        final Path pluginsDir = tempDir.resolve("plugins");
        Files.createDirectories(pluginsDir);
        final Path bukkitYml = tempDir.resolve("bukkit.yml");
        Files.writeString(bukkitYml, "settings:\n  update-folder: ''\n", StandardCharsets.UTF_8);
        final joptsimple.OptionParser parser = new joptsimple.OptionParser();
        parser.accepts("plugins").withRequiredArg().ofType(java.io.File.class);
        parser.accepts("bukkit-settings").withRequiredArg().ofType(java.io.File.class);
        io.papermc.paper.plugin.PluginInitializerManager.init(parser.parse(
            "--plugins", pluginsDir.toString(),
            "--bukkit-settings", bukkitYml.toString()
        ));

        final Path spigotJar = createPluginJar(tempDir, "approved-spigot.jar", "plugin.yml", """
            name: ApprovedSpigot
            version: 2.1.0
            main: com.example.ApprovedSpigot
            api-version: '1.21'
            """);
        final Path paperJar = createPluginJar(tempDir, "approved-paper.jar", "paper-plugin.yml", """
            name: ApprovedPaper
            version: 3.0.0
            main: com.example.ApprovedPaper
            api-version: '1.21'
            """);

        final CapturingEntrypointHandler handler = new CapturingEntrypointHandler();

        try (final JarFile jf = new JarFile(spigotJar.toFile())) {
            final SpigotPluginProvider provider = PluginFileType.SPIGOT.register(handler, jf, spigotJar);
            // Must NOT pretend plugin is Folia-supported
            assertFalse(provider.getMeta().isFoliaSupported());
        }
        try (final JarFile jf = new JarFile(paperJar.toFile())) {
            final PaperPluginParent parent = PluginFileType.PAPER.register(handler, jf, paperJar);
            assertNotNull(parent);
            assertEquals(2, handler.pluginProviders.size());
            assertFalse(handler.pluginProviders.get(1).getMeta().isFoliaSupported());
        }

        final HaybaleCompatibilityRegistry.PluginRecord spigotRec = HaybaleCompatibilityManager.getRegistry().getRecord("ApprovedSpigot").orElseThrow();
        assertTrue(spigotRec.allowedToLoad());
        assertFalse(spigotRec.declaredFoliaSupported());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, spigotRec.status());

        final HaybaleCompatibilityRegistry.PluginRecord paperRec = HaybaleCompatibilityManager.getRegistry().getRecord("ApprovedPaper").orElseThrow();
        assertTrue(paperRec.allowedToLoad());
        assertFalse(paperRec.declaredFoliaSupported());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, paperRec.status());
    }

    @Test
    void testBlockedListOverridesDeclaredSupportAndProvidesAlias(@TempDir final Path tempDir) throws Exception {
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("BlockedPlugin"),
            Set.of("BlockedPlugin", "BlockedAlias"),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        ));

        final Path blockedMarkedJar = createPluginJar(tempDir, "blocked-marked.jar", "plugin.yml", """
            name: BlockedPlugin
            version: 1.0.0
            main: com.example.BlockedPlugin
            api-version: '1.21'
            folia-supported: true
            """);
        final Path aliasJar = createPluginJar(tempDir, "alias-plugin.jar", "plugin.yml", """
            name: WrapperPlugin
            version: 1.0.0
            main: com.example.WrapperPlugin
            api-version: '1.21'
            folia-supported: true
            provides:
              - BlockedAlias
            """);

        final CapturingEntrypointHandler handler = new CapturingEntrypointHandler();
        try (final JarFile jf = new JarFile(blockedMarkedJar.toFile())) {
            assertThrows(RuntimeException.class, () -> PluginFileType.SPIGOT.register(handler, jf, blockedMarkedJar));
        }
        try (final JarFile jf = new JarFile(aliasJar.toFile())) {
            assertThrows(RuntimeException.class, () -> PluginFileType.SPIGOT.register(handler, jf, aliasJar));
        }

        assertTrue(handler.pluginProviders.isEmpty());
        assertEquals(
            PluginCompatibilityStatus.KNOWN_INCOMPATIBLE,
            HaybaleCompatibilityManager.getRegistry().getRecord("BlockedPlugin").orElseThrow().status()
        );
        assertEquals(
            PluginCompatibilityStatus.KNOWN_INCOMPATIBLE,
            HaybaleCompatibilityManager.getRegistry().getRecord("WrapperPlugin").orElseThrow().status()
        );
    }

    @Test
    void testNormalSpigotMetadataValidationStillRuns(@TempDir final Path tempDir) throws Exception {
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("paper", "bad name"),
            Set.of(),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        ));

        final Path reservedJar = createPluginJar(tempDir, "reserved.jar", "plugin.yml", """
            name: paper
            version: 1.0.0
            main: com.example.Reserved
            api-version: '1.21'
            """);
        final Path spaceJar = createPluginJar(tempDir, "space.jar", "plugin.yml", """
            name: bad name
            version: 1.0.0
            main: com.example.Space
            api-version: '1.21'
            """);

        final CapturingEntrypointHandler handler = new CapturingEntrypointHandler();
        try (final JarFile jf = new JarFile(reservedJar.toFile())) {
            assertThrows(InvalidDescriptionException.class, () -> PluginFileType.SPIGOT.register(handler, jf, reservedJar));
        }
        try (final JarFile jf = new JarFile(spaceJar.toFile())) {
            assertThrows(InvalidDescriptionException.class, () -> PluginFileType.SPIGOT.register(handler, jf, spaceJar));
        }
    }

    @Test
    void testDependencyOrderingPreservedWithExperimentalPlugin(@TempDir final Path tempDir) throws Exception {
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("DependentLegacy"),
            Set.of(),
            false,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        ));

        // Register dependent BEFORE dependency to verify topological sort orders CoreLib first
        final Path dependentJar = createPluginJar(tempDir, "dependent.jar", "plugin.yml", """
            name: DependentLegacy
            version: 1.0.0
            main: com.example.DependentLegacy
            api-version: '1.21'
            depend: [CoreLib]
            """);
        final Path coreJar = createPluginJar(tempDir, "core.jar", "plugin.yml", """
            name: CoreLib
            version: 1.0.0
            main: com.example.CoreLib
            api-version: '1.21'
            folia-supported: true
            """);

        final CapturingEntrypointHandler handler = new CapturingEntrypointHandler();
        try (final JarFile depJf = new JarFile(dependentJar.toFile());
             final JarFile coreJf = new JarFile(coreJar.toFile())) {
            PluginFileType.SPIGOT.register(handler, depJf, dependentJar);
            PluginFileType.SPIGOT.register(handler, coreJf, coreJar);

            final List<String> loadOrder = new ArrayList<>();
            final ModernPluginLoadingStrategy<String> strategy = new ModernPluginLoadingStrategy<>(new ProviderConfiguration<>() {
                @Override
                public void applyContext(final PluginProvider<String> provider, final DependencyContext dependencyContext) {
                }

                @Override
                public boolean load(final PluginProvider<String> provider, final String provided) {
                    loadOrder.add(provided);
                    return true;
                }
            });

            final List<PluginProvider<String>> stubProviders = handler.pluginProviders.stream()
                .map(raw -> (PluginProvider<String>) new PluginProvider<String>() {
                    @Override
                    public Path getSource() {
                        return raw.getSource();
                    }

                    @Override
                    public JarFile file() {
                        return raw.file();
                    }

                    @Override
                    public String createInstance() {
                        return raw.getMeta().getName();
                    }

                    @Override
                    public io.papermc.paper.plugin.configuration.PluginMeta getMeta() {
                        return raw.getMeta();
                    }

                    @Override
                    public net.kyori.adventure.text.logger.slf4j.ComponentLogger getLogger() {
                        return raw.getLogger();
                    }

                    @Override
                    public io.papermc.paper.plugin.provider.configuration.LoadOrderConfiguration createConfiguration(
                        final java.util.Map<String, PluginProvider<?>> toLoad
                    ) {
                        return raw.createConfiguration(toLoad);
                    }

                    @Override
                    public java.util.List<String> validateDependencies(final DependencyContext context) {
                        return raw.validateDependencies(context);
                    }
                })
                .toList();

            final MetaDependencyTree tree = new SimpleMetaDependencyTree(GraphBuilder.directed().build());
            strategy.loadProviders(stubProviders, tree);

            assertEquals(List.of("CoreLib", "DependentLegacy"), loadOrder);
        }
    }

    @Test
    void testSpigotCheckSupportedEvaluateHonorsPolicyAndProvidesBlocklist() throws Exception {
        final org.bukkit.plugin.PluginDescriptionFile unmarkedPdf = new org.bukkit.plugin.PluginDescriptionFile(
            new java.io.StringReader("""
                name: FastAsyncWorldEdit
                version: 2.16.3
                main: com.sk89q.worldedit.bukkit.WorldEditPlugin
                api-version: '1.21'
                """)
        );
        final org.bukkit.plugin.PluginDescriptionFile blockedAliasPdf = new org.bukkit.plugin.PluginDescriptionFile(
            new java.io.StringReader("""
                name: WrapperFolia
                version: 1.0.0
                main: com.example.WrapperFolia
                api-version: '1.21'
                folia-supported: true
                provides:
                  - BlockedAlias
                """)
        );

        // Strict fallback rejects unmarked Spigot plugin
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.strictFallback());
        assertFalse(HaybalePluginLoadGate.evaluate(unmarkedPdf).allowed());

        // Default config (enabled=true, mode=ALLOW_UNMARKED) allows unmarked Spigot plugin without config list, while preserving isFoliaSupported()=false
        HaybaleCompatibilityManager.setConfigForTesting(HaybaleCompatibilityConfig.defaults());
        final PluginCompatibilityDecision defaultAllowed = HaybalePluginLoadGate.evaluate(unmarkedPdf);
        assertTrue(defaultAllowed.allowed());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, defaultAllowed.status());
        assertTrue(defaultAllowed.warnOnLoad());
        assertFalse(unmarkedPdf.isFoliaSupported());

        // Experimental approval allows unmarked Spigot plugin without mutating isFoliaSupported()
        HaybaleCompatibilityManager.setConfigForTesting(new HaybaleCompatibilityConfig(
            true,
            HaybaleCompatibilityConfig.PluginLoadingMode.EXPERIMENTAL,
            Set.of("FastAsyncWorldEdit"),
            Set.of("BlockedAlias"),
            true,
            false,
            HaybaleCompatibilityConfig.LegacySyncSchedulerMode.REJECT,
            Set.of(),
            true,
            25
        ));

        final PluginCompatibilityDecision allowed = HaybalePluginLoadGate.evaluate(unmarkedPdf);
        assertTrue(allowed.allowed());
        assertEquals(PluginCompatibilityStatus.EXPERIMENTAL_APPROVED, allowed.status());
        assertFalse(unmarkedPdf.isFoliaSupported());

        // Blocked provides alias is still rejected even if folia-supported: true
        final PluginCompatibilityDecision blocked = HaybalePluginLoadGate.evaluate(blockedAliasPdf);
        assertFalse(blocked.allowed());
        assertEquals(PluginCompatibilityStatus.KNOWN_INCOMPATIBLE, blocked.status());
    }

    private static Path createPluginJar(final Path dir, final String fileName, final String descriptorName, final String yaml) throws IOException {
        final Path jarPath = dir.resolve(fileName);
        try (final JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
            jos.putNextEntry(new JarEntry(descriptorName));
            jos.write(yaml.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return jarPath;
    }

    private static final class CapturingEntrypointHandler implements EntrypointHandler {
        final List<PluginProvider<?>> pluginProviders = new ArrayList<>();

        @Override
        public <T> void register(final Entrypoint<T> entrypoint, final PluginProvider<T> provider) {
            if (entrypoint == Entrypoint.PLUGIN) {
                this.pluginProviders.add(provider);
            }
        }

        @Override
        public void enter(final Entrypoint<?> entrypoint) {
        }
    }
}
