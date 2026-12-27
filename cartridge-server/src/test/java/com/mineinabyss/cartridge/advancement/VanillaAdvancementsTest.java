package com.mineinabyss.cartridge.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.ServerAdvancementManager;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@AllFeatures
class VanillaAdvancementsTest {

    private final ServerAdvancementManager manager = RegistryHelper.context().datapack().getAdvancements();
    private final Map<Identifier, AdvancementHolder> original = this.manager.advancements;

    @AfterEach
    void restoreSharedAdvancements() {
        this.manager.advancements = this.original;
        this.manager.tree().clear();
        this.manager.tree().addAll(this.original.values());
    }

    @Test
    void onlyRecipeAdvancementsAreLeft() {
        final Identifier tab = Identifier.withDefaultNamespace("story/root");
        assertNotNull(this.manager.get(tab));

        VanillaAdvancements.removeFrom(this.manager);

        assertNull(this.manager.get(tab));
        assertNull(this.manager.tree().get(tab));
        assertNotNull(this.manager.get(Identifier.withDefaultNamespace("recipes/misc/stick")));
        assertEquals(this.manager.getAllAdvancements().size(), this.manager.tree().nodes().size());
        assertTrue(this.manager.tree().nodes().stream().allMatch(node -> node.advancement().display().isEmpty()));
    }
}
