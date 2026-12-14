package io.haybale.haybale.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.haybale.haybale.version.HaybaleVersionFetcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class VersionSubCommand implements HaybaleSubCommand {

    @Override
    public String getName() {
        return "version";
    }

    @Override
    public String getDescription() {
        return "Displays Haybale server version, build, and runtime information";
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> construct(
        final LiteralArgumentBuilder<CommandSourceStack> base,
        final CommandBuildContext context
    ) {
        return base.executes(cmdContext -> {
            cmdContext.getSource().getBukkitSender().sendMessage(
                HaybaleVersionFetcher.buildVersionComponent(
                    io.papermc.paper.ServerBuildInfo.buildInfo(),
                    HaybaleVersionFetcher.getCachedUpdateStatus()
                )
            );
            return Command.SINGLE_SUCCESS;
        });
    }
}
