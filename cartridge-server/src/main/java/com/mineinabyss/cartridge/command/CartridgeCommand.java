package com.mineinabyss.cartridge.command;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mineinabyss.cartridge.region.CartridgeRegions;
import com.mineinabyss.cartridge.region.Region;
import com.mineinabyss.cartridge.region.RegionFlag;
import com.mineinabyss.cartridge.region.RegionPlayerSettings;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.jspecify.annotations.NullMarked;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.AQUA;
import static net.kyori.adventure.text.format.NamedTextColor.GOLD;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;
import static net.kyori.adventure.text.format.NamedTextColor.GREEN;
import static net.kyori.adventure.text.format.NamedTextColor.RED;
import static net.kyori.adventure.text.format.NamedTextColor.YELLOW;

@NullMarked
public final class CartridgeCommand {
    public static final String DESCRIPTION = "Cartridge server commands";
    private static final String RELOAD_PERMISSION = "cartridge.command.reload";
    private static final String REGION_PERMISSION = "cartridge.command.region";

    private CartridgeCommand() {
    }

    public static LiteralCommandNode<CommandSourceStack> create() {
        return Commands.literal("cartridge")
            .requires(source -> source.getSender().hasPermission(RELOAD_PERMISSION) || source.getSender().hasPermission(REGION_PERMISSION) || source.getSender().hasPermission(BiomeCommand.PERMISSION) || source.getSender().hasPermission(LightCommand.PERMISSION))
            .then(Commands.literal("reload")
                .requires(source -> source.getSender().hasPermission(RELOAD_PERMISSION))
                .executes(CartridgeCommand::reloadConfig))
            .then(Commands.literal("region")
                .requires(source -> source.getSender().hasPermission(REGION_PERMISSION))
                .then(Commands.literal("reload").executes(CartridgeCommand::reload))
                .then(Commands.literal("info").executes(CartridgeCommand::info))
                .then(Commands.literal("list").executes(CartridgeCommand::list))
                .then(Commands.literal("set")
                    .then(Commands.argument("region", StringArgumentType.word())
                        .suggests((context, builder) -> suggest(builder, CartridgeRegions.instance().regionNames(context.getSource().getLocation().getWorld().getName())))
                        .then(Commands.argument("flag", StringArgumentType.word())
                            .suggests((context, builder) -> suggest(builder, Arrays.stream(RegionFlag.values()).map(RegionFlag::key).toList()))
                            .then(Commands.argument("value", StringArgumentType.word())
                                .suggests((context, builder) -> suggest(builder, List.of("allow", "deny", "unset")))
                                .executes(CartridgeCommand::setFlag))))))
            .then(BiomeCommand.create())
            .then(LightCommand.create())
            .build();
    }

    private static int reloadConfig(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final CartridgeGlobalConfig.Gameplay previous = CartridgeGlobalConfig.get().gameplay;
        final CartridgeGlobalConfig.StripLighting previousLight = CartridgeGlobalConfig.get().stripLighting;
        try {
            CartridgeGlobalConfig.reload();
        } catch (final Exception e) {
            sender.sendMessage(text("Could not reload cartridge-global.yml, keeping the previous config: " + e.getMessage(), RED));
            return 0;
        }

        sender.sendMessage(text("Reloaded cartridge-global.yml", GREEN));
        final CartridgeGlobalConfig.Gameplay current = CartridgeGlobalConfig.get().gameplay;
        if (!previous.disabledRecipes.equals(current.disabledRecipes) || previous.disableVanillaAdvancements != current.disableVanillaAdvancements) {
            sender.sendMessage(text("The disabledRecipes or disableVanillaAdvancements change needs a restart or /minecraft:reload", YELLOW));
        }
        if (!previousLight.equals(CartridgeGlobalConfig.get().stripLighting)) LightCommand.apply(sender);
        return Command.SINGLE_SUCCESS;
    }

    private static int reload(final CommandContext<CommandSourceStack> context) {
        return reloadRegions(context.getSource().getSender());
    }

    private static int reloadRegions(final CommandSender sender) {
        final List<String> warnings;
        try {
            warnings = CartridgeRegions.instance().reload();
        } catch (final Exception e) {
            sender.sendMessage(text("Could not reload regions, keeping the previous ones: " + e.getMessage(), RED));
            return 0;
        }

        for (final Player player : Bukkit.getOnlinePlayers()) {
            RegionPlayerSettings.refresh(CartridgeRegions.instance(), player, player.getLocation());
        }
        warnings.forEach(warning -> sender.sendMessage(text(warning, YELLOW)));
        sender.sendMessage(text("Reloaded regions with " + warnings.size() + " warning(s)", GREEN));
        return Command.SINGLE_SUCCESS;
    }

    private static int setFlag(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final String worldName = context.getSource().getLocation().getWorld().getName();
        final String regionName = StringArgumentType.getString(context, "region");
        final String flagName = StringArgumentType.getString(context, "flag");
        final String valueName = StringArgumentType.getString(context, "value");

        final RegionFlag flag = RegionFlag.byKey(flagName);
        if (flag == null) {
            sender.sendMessage(text("Unknown flag " + flagName, RED));
            return 0;
        }
        if (!List.of("allow", "deny", "unset").contains(valueName)) {
            sender.sendMessage(text("Value must be allow, deny or unset", RED));
            return 0;
        }
        final Boolean value = valueName.equals("unset") ? null : valueName.equals("allow");

        try {
            CartridgeRegions.instance().setFlag(worldName, regionName, flag, value);
        } catch (final Exception e) {
            sender.sendMessage(text("Could not set " + flag.key() + " on " + regionName + ": " + e.getMessage(), RED));
            return 0;
        }
        sender.sendMessage(text("Set " + flag.key() + " to " + valueName + " on " + regionName + " in " + worldName, GREEN));
        return reloadRegions(sender);
    }

    private static CompletableFuture<Suggestions> suggest(final SuggestionsBuilder builder, final Collection<String> options) {
        final String remaining = builder.getRemainingLowerCase();
        options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(remaining)).sorted().forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static int info(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final Location location = context.getSource().getLocation();
        final CartridgeRegions regions = CartridgeRegions.instance();

        final List<Region> here = regions.regionsAt(location, true);
        sender.sendMessage(text("Regions here: ", GOLD).append(here.isEmpty()
            ? text("none", GRAY)
            : text(String.join(", ", here.stream().map(region -> region.bounds() == null ? region.name() : region.name() + " (" + region.priority() + ")").toList()), YELLOW)));

        for (final RegionFlag flag : RegionFlag.values()) {
            final Boolean value = regions.query(location, flag);
            if (value == null) continue;
            Component line = text(" " + flag.key() + ": ", GRAY)
                .append(text(value ? "allow" : "deny", value ? GREEN : RED));
            if (sender instanceof Player player && Boolean.FALSE.equals(value) && regions.isAllowed(player, location, flag)) {
                line = line.append(text(" (bypassed)", YELLOW));
            }
            sender.sendMessage(line);
        }

        final Set<EntityType> denySpawn = regions.denySpawn(location);
        if (!denySpawn.isEmpty()) {
            sender.sendMessage(text(" " + CartridgeRegions.DENY_SPAWN + ": ", GRAY).append(text(entityTypesText(denySpawn), RED)));
        }

        final Set<Path> files = new LinkedHashSet<>();
        for (final Region region : here) {
            final Path file = regions.sourceFile(location.getWorld().getName(), region.name());
            if (file != null) files.add(file);
        }
        Component buttons = Component.empty();
        for (final Path file : files) {
            final String yaml;
            try {
                yaml = Files.readString(file);
            } catch (final IOException e) {
                sender.sendMessage(text("Could not read " + file + ": " + e.getMessage(), RED));
                continue;
            }
            buttons = buttons.append(text("[Copy " + file.getFileName() + "]", AQUA)
                .hoverEvent(HoverEvent.showText(text("Copies " + file + " as it is on disk, " + yaml.lines().count() + " lines", GRAY)))
                .clickEvent(ClickEvent.copyToClipboard(yaml)))
                .append(text(" "));
        }
        if (!files.isEmpty()) sender.sendMessage(buttons);
        return Command.SINGLE_SUCCESS;
    }

    private static String lineage(final Region region) {
        return (region.parent() == null ? "" : ", child of " + region.parent().name()) + (region.inherit() == null ? "" : ", inherits " + region.inherit().name());
    }

    private static int list(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        CartridgeRegions.instance().worlds().forEach((worldName, world) -> {
            sender.sendMessage(text(worldName, GOLD));
            if (world.global() != null) {
                sender.sendMessage(text(" " + CartridgeRegions.GLOBAL_REGION + " " + flagsText(world.global()), GRAY));
            }
            for (final Region region : world.templates()) {
                sender.sendMessage(text(" " + region.name() + " (template" + lineage(region) + ") " + flagsText(region), GRAY));
            }
            for (final Region region : world.regions()) {
                final BoundingBox box = region.bounds();
                sender.sendMessage(text(" " + region.name() + " (" + region.priority() + lineage(region) + ") ", YELLOW)
                    .append(text("%d %d %d -> %d %d %d %s".formatted(
                        (int) box.getMinX(), (int) box.getMinY(), (int) box.getMinZ(),
                        (int) box.getMaxX() - 1, (int) box.getMaxY() - 1, (int) box.getMaxZ() - 1,
                        flagsText(region)
                    ), GRAY)));
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private static String flagsText(final Region region) {
        final List<String> flags = new ArrayList<>(region.flags().entrySet().stream()
            .map(entry -> entry.getKey().key() + "=" + (entry.getValue() ? "allow" : "deny"))
            .toList());
        if (region.denySpawn() != null) flags.add(CartridgeRegions.DENY_SPAWN + "=" + entityTypesText(region.denySpawn()));
        region.settings().forEach((key, value) -> flags.add(key + "=" + value));
        return flags.toString();
    }

    private static String entityTypesText(final Set<EntityType> types) {
        return types.stream().map(type -> type.getKey().getKey()).toList().toString();
    }
}
