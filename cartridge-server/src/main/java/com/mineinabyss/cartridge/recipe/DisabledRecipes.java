package com.mineinabyss.cartridge.recipe;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mojang.logging.LogUtils;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;

@NullMarked
public final class DisabledRecipes {

    private static final Logger LOGGER = LogUtils.getClassLogger();

    public static final List<String> DEFAULTS = List.of(
        "minecraft:*_sword",
        "minecraft:*_pickaxe",
        "minecraft:*_axe",
        "minecraft:*_shovel",
        "minecraft:*_hoe",
        "minecraft:*_spear",
        "minecraft:leather_helmet",
        "minecraft:golden_helmet",
        "minecraft:copper_helmet",
        "minecraft:iron_helmet",
        "minecraft:diamond_helmet",
        "minecraft:*_chestplate",
        "minecraft:*_leggings",
        "minecraft:*_boots",
        "minecraft:netherite_sword_smithing",
        "minecraft:netherite_pickaxe_smithing",
        "minecraft:netherite_axe_smithing",
        "minecraft:netherite_shovel_smithing",
        "minecraft:netherite_hoe_smithing",
        "minecraft:netherite_spear_smithing",
        "minecraft:netherite_helmet_smithing",
        "minecraft:netherite_chestplate_smithing",
        "minecraft:netherite_leggings_smithing",
        "minecraft:netherite_boots_smithing",
        "minecraft:netherite_upgrade_smithing_template",
        "minecraft:*_armor_trim_smithing_template",
        "minecraft:shears",
        "minecraft:mace",
        "minecraft:golden_apple",
        "minecraft:golden_carrot",
        "minecraft:bread",
        "minecraft:cake",
        "minecraft:rabbit_stew_from_*",
        "minecraft:dried_ghast",
        "minecraft:*_harness",
        "minecraft:leather_horse_armor",
        "minecraft:wolf_armor",
        "minecraft:tnt",
        "minecraft:tnt_minecart",
        "minecraft:end_crystal",
        "minecraft:beacon",
        "minecraft:ender_eye",
        "minecraft:fermented_spider_eye",
        "minecraft:item_frame",
        "minecraft:leather",
        "minecraft:saddle",
        "minecraft:name_tag",
        "minecraft:bundle",
        "minecraft:turtle_helmet",
        "minecraft:bow",
        "minecraft:crossbow",
        "minecraft:fishing_rod",
        "minecraft:book",
        "minecraft:conduit",
        "minecraft:wind_charge",
        "minecraft:carrot_on_a_stick",
        "minecraft:warped_fungus_on_a_stick",
        "minecraft:brewing/*"
    );

    private DisabledRecipes() {
    }

    /**
     * Needs a {@link RecipeManager#finalizeRecipeLoading} afterwards
     */
    public static void removeFrom(final RecipeManager manager) {
        int removed = 0;
        for (final String pattern : CartridgeGlobalConfig.get().gameplay.disabledRecipes) {
            final Predicate<String> matcher = matcher(pattern);
            final List<RecipeHolder<?>> matching = manager.getRecipes().stream()
                .filter(recipe -> matcher.test(recipe.id().identifier().toString()))
                .toList();
            if (matching.isEmpty()) {
                LOGGER.warn("Disabled recipe {} matches no recipe that is still enabled", pattern);
            }
            matching.forEach(recipe -> manager.recipes.removeRecipe(recipe.id()));
            removed += matching.size();
        }
        LOGGER.info("Disabled {} recipes", removed);
    }

    static Predicate<String> matcher(final String pattern) {
        final String regex = Arrays.stream(pattern.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining(".*"));
        return Pattern.compile(regex).asMatchPredicate();
    }
}
