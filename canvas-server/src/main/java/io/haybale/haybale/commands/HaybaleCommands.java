package io.haybale.haybale.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.Permissions;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class HaybaleCommands {

    public static final HaybaleCommands INSTANCE = new HaybaleCommands();

    private static final TextColor HEADER = TextColor.color(0xFACC15);
    private static final TextColor PRIMARY = TextColor.color(0xCA8A04);
    private static final TextColor INFORMATION = TextColor.color(0xFEF9C3);
    private static final TextColor MUTED = TextColor.color(0x94A3B8);

    private final List<HaybaleSubCommand> subCommands = new CopyOnWriteArrayList<>();

    private HaybaleCommands() {
        this.subCommands.add(new VersionSubCommand());
        this.subCommands.add(new CompatibilitySubCommand());
        this.subCommands.add(new DiagnosticsSubCommand());
    }

    public static void register(final HaybaleSubCommand subCommand) {
        INSTANCE.subCommands.add(subCommand);
    }

    public static Predicate<CommandSourceStack> permission(final String node) {
        return source -> source.hasPermission(Permissions.COMMANDS_ADMIN, "haybale.command." + node);
    }

    public void build(final CommandDispatcher<CommandSourceStack> dispatcher, final CommandBuildContext context) {
        final LiteralArgumentBuilder<CommandSourceStack> root = LiteralArgumentBuilder.<CommandSourceStack>literal("haybale")
            .requires(source -> {
                if (permission("root").test(source)) {
                    return true;
                }
                for (final HaybaleSubCommand sub : this.subCommands) {
                    if (permission(sub.getName()).test(source)) {
                        return true;
                    }
                }
                return false;
            })
            .executes(cmdContext -> {
                final TextComponent.Builder builder = Component.text()
                    .append(Component.text("---- ", MUTED, TextDecoration.BOLD))
                    .append(Component.text("Haybale Commands", HEADER, TextDecoration.BOLD))
                    .append(Component.text(" ----", MUTED, TextDecoration.BOLD));
                for (final HaybaleSubCommand sub : this.subCommands) {
                    if (permission(sub.getName()).test(cmdContext.getSource())) {
                        builder.appendNewline()
                            .append(Component.text(" /haybale " + sub.getName(), PRIMARY))
                            .append(Component.text(" - " + sub.getDescription(), INFORMATION));
                    }
                }
                cmdContext.getSource().getBukkitSender().sendMessage(builder.build());
                return Command.SINGLE_SUCCESS;
            });

        for (final HaybaleSubCommand sub : this.subCommands) {
            final String name = sub.getName();
            root.then(sub.construct(LiteralArgumentBuilder.<CommandSourceStack>literal(name).requires(permission(name)), context));
        }

        dispatcher.register(root);
    }
}
