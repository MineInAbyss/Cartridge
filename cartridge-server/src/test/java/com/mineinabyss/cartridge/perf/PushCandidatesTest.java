package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.level.Level;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class PushCandidatesTest {
    private abstract static class TestLiving extends LivingEntity {
        TestLiving(final EntityType<? extends LivingEntity> type, final Level level) {
            super(type, level);
        }
    }

    @Test
    void onlyClassesThatCanBePushableAreCandidates() {
        for (final Class<?> type : List.of(ItemEntity.class, ExperienceOrb.class, Display.ItemDisplay.class, Interaction.class, Arrow.class, Marker.class)) {
            assertFalse(PushCandidates.mayBePushable(type, Set.of()), type::getName);
        }
        for (final Class<?> type : List.of(Zombie.class, Allay.class, ArmorStand.class, Minecart.class, Boat.class, Warden.class, TestLiving.class)) {
            assertTrue(PushCandidates.mayBePushable(type, Set.of()), type::getName);
        }
    }

    @Test
    void listedClassesAreNeverCandidates() {
        assertFalse(PushCandidates.mayBePushable(Zombie.class, Set.of(Zombie.class.getName())));
        assertTrue(PushCandidates.mayBePushable(TestLiving.class, Set.of(Zombie.class.getName())));
    }
}
