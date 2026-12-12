package io.haybale.haybale.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.threadedregions.TickRegions;
import io.haybale.haybale.compat.HaybaleCompatibilityConfig;
import io.haybale.haybale.compat.HaybaleCompatibilityManager;
import io.haybale.haybale.compat.HaybaleCompatibilityRegistry;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import org.jspecify.annotations.NullMarked;

/**
 * Implements {@code /haybale diagnostics}.
 */
@NullMarked
public final class DiagnosticsSubCommand implements HaybaleSubCommand {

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
        return base.executes(cmdContext -> {
            cmdContext.getSource().getBukkitSender().sendMessage(
                buildDiagnosticsComponent(HaybaleCompatibilityManager.getConfig(), HaybaleCompatibilityManager.getRegistry())
            );
            return Command.SINGLE_SUCCESS;
        });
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

        builder.append(Component.text(" Region Scheduler: ", PRIMARY))
            .append(Component.text(schedulerInfo, INFORMATION))
            .append(Component.text(" | Telemetry: ", PRIMARY))
            .append(Component.text(config.recordRuntimeFailures() ? "ON" : "OFF", INFORMATION))
            .appendNewline();

        builder.append(Component.text(" Heap: ", PRIMARY))
            .append(Component.text(usedMb + " MB / " + (maxMb > 0 ? maxMb + " MB" : "unlimited"), INFORMATION))
            .append(Component.text(" | CPUs: " + runtime.availableProcessors(), MUTED))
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

        return builder.build();
    }
}
