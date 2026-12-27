package com.mineinabyss.cartridge.advancement;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Maps;
import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.server.ServerAdvancementManager;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class VanillaAdvancements {

    private VanillaAdvancements() {
    }

    public static void removeFrom(final ServerAdvancementManager manager) {
        if (!CartridgeGlobalConfig.get().gameplay.disableVanillaAdvancements) return;

        manager.advancements = ImmutableMap.copyOf(Maps.filterKeys(manager.advancements, id -> !isInVanillaTab(id)));
        manager.tree().clear();
        manager.tree().addAll(manager.advancements.values());
        manager.tree().repositionNodes();
    }

    /**
     * The recipe advancements have no tab and unlock recipes in the recipe book
     */
    private static boolean isInVanillaTab(final Identifier id) {
        return id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) && !id.getPath().startsWith("recipes/");
    }
}
