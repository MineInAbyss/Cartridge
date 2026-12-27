package com.mineinabyss.cartridge.recipe;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeType;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@AllFeatures
class DisabledRecipesTest {

    private final RecipeManager manager = RegistryHelper.context().datapack().getRecipeManager();
    private final RecipeMap original = this.manager.recipes;

    @AfterEach
    void restoreSharedRecipes() {
        this.manager.recipes = this.original;
    }

    @Test
    void defaultsRemoveListedRecipesOnly() {
        this.manager.recipes = RecipeMap.createEmpty();
        this.original.values().forEach(this.manager.recipes::addRecipe);
        DisabledRecipes.removeFrom(this.manager);

        final Set<String> left = this.manager.getRecipes().stream().map(recipe -> recipe.id().identifier().getPath()).collect(Collectors.toSet());
        for (final String removed : Set.of("wooden_sword", "copper_spear", "leather_boots", "netherite_axe_smithing", "bolt_armor_trim_smithing_template", "rabbit_stew_from_red_mushroom", "dye_red_harness", "tnt_minecart", "ender_eye", "turtle_helmet", "bow", "bundle", "leather", "book")) {
            assertFalse(left.contains(removed), removed);
        }
        for (final String kept : Set.of("red_bundle", "glow_item_frame", "bookshelf", "bowl", "shield", "stick", "bolt_armor_trim_smithing_template_smithing_trim", "leather_boots_dyed", "netherite_horse_armor_smithing", "brewing_stand")) {
            assertTrue(left.contains(kept), kept);
        }
        assertTrue(this.manager.recipes.byType(RecipeType.BREWING).isEmpty());
    }

    @Test
    void everyDefaultMatchesARecipe() {
        for (final String pattern : DisabledRecipes.DEFAULTS) {
            assertTrue(this.original.values().stream().anyMatch(recipe -> DisabledRecipes.matcher(pattern).test(recipe.id().identifier().toString())), pattern);
        }
    }

    @Test
    void starMatchesAnyText() {
        assertTrue(DisabledRecipes.matcher("minecraft:*_axe").test("minecraft:iron_axe"));
        assertFalse(DisabledRecipes.matcher("minecraft:*_axe").test("minecraft:iron_pickaxe"));
        assertFalse(DisabledRecipes.matcher("minecraft:tnt").test("minecraft:tnt_minecart"));
        assertFalse(DisabledRecipes.matcher("minecraft:*_axe").test("geary:iron_axe"));
    }
}
