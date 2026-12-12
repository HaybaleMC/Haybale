package io.haybale.haybale.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import org.jspecify.annotations.NullMarked;

@NullMarked
public interface HaybaleSubCommand {

    String getName();

    String getDescription();

    LiteralArgumentBuilder<CommandSourceStack> construct(LiteralArgumentBuilder<CommandSourceStack> base, CommandBuildContext context);
}
