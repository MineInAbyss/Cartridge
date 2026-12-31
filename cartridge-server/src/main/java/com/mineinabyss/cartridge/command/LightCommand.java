package com.mineinabyss.cartridge.command;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mineinabyss.cartridge.light.StripLights;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftWorld;
import org.jspecify.annotations.NullMarked;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.GOLD;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;
import static net.kyori.adventure.text.format.NamedTextColor.GREEN;
import static net.kyori.adventure.text.format.NamedTextColor.RED;
import static net.kyori.adventure.text.format.NamedTextColor.YELLOW;

@NullMarked
final class LightCommand {
    static final String PERMISSION = "cartridge.command.light";

    private LightCommand() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("light")
            .requires(source -> source.getSender().hasPermission(PERMISSION))
            .executes(LightCommand::info)
            .then(Commands.literal("on").executes(context -> setEnabled(context, true)))
            .then(Commands.literal("off").executes(context -> setEnabled(context, false)))
            .then(Commands.literal("scan").executes(LightCommand::scan));
    }

    private static int info(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final ServerLevel level = level(context);
        sender.sendMessage(status());

        final String world = level.getWorld().getName();
        if (!StripLights.isEnabledIn(level)) {
            sender.sendMessage(text(world + " is not in stripLighting.worlds", YELLOW));
        } else if (!StripLights.hasMap(level)) {
            sender.sendMessage(text(world + " has no map yet, make it with /cartridge light scan", YELLOW));
        } else {
            sender.sendMessage(text(world + " has " + StripLights.of(level).shadedChunks() + " shaded chunks, " + StripLights.outdatedChunks(level) + " loaded ones still wait for new light", GRAY));
        }
        return Command.SINGLE_SUCCESS;
    }

    private static Component status() {
        final boolean enabled = CartridgeGlobalConfig.get().stripLighting.enabled();
        return text("Strip lighting is " + (enabled ? "on" : "off"), enabled ? GREEN : GOLD);
    }

    private static int setEnabled(final CommandContext<CommandSourceStack> context, final boolean enabled) {
        final CommandSender sender = context.getSource().getSender();
        try {
            CartridgeGlobalConfig.set("stripLighting.enabled", enabled);
        } catch (final Exception e) {
            sender.sendMessage(text("Could not change cartridge-global.yml: " + e.getMessage(), RED));
            return 0;
        }
        apply(sender);
        return Command.SINGLE_SUCCESS;
    }

    static void apply(final CommandSender sender) {
        sender.sendMessage(status());
        StripLights.apply(MinecraftServer.getServer(), report -> sender.sendMessage(text(report, GRAY)));
    }

    private static int scan(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final ServerLevel level = level(context);
        if (!StripLights.isEnabledIn(level)) {
            sender.sendMessage(text(level.getWorld().getName() + " is not in stripLighting.worlds", RED));
            return 0;
        }

        sender.sendMessage(text("Reading the saved chunks of " + level.getWorld().getName() + ", blocks changed since the last save are missed", YELLOW));
        final long start = System.nanoTime();
        StripLights.scan(level).whenCompleteAsync((scan, error) -> {
            if (error != null) {
                sender.sendMessage(text("Scan failed: " + error.getMessage(), RED));
                return;
            }
            sender.sendMessage(text("Read " + scan.chunks() + " chunks in " + (System.nanoTime() - start) / 1_000_000_000L + " s, " + scan.shaded() + " are shaded" + (scan.unreadable() == 0 ? "" : ", " + scan.unreadable() + " could not be read"), GREEN));
            StripLights.apply(level.getServer(), report -> sender.sendMessage(text(report, GRAY)));
        }, level.getServer());
        return Command.SINGLE_SUCCESS;
    }

    private static ServerLevel level(final CommandContext<CommandSourceStack> context) {
        return ((CraftWorld) context.getSource().getLocation().getWorld()).getHandle();
    }
}
