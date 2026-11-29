package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.InsideBlockEffectType;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class InsideBlockKindTest {
    private static final class Recorder implements InsideBlockEffectApplier {
        final List<InsideBlockEffectType> applied = new ArrayList<>();

        @Override
        public void apply(final InsideBlockEffectType type) {
            this.applied.add(type);
        }

        @Override
        public void runBefore(final InsideBlockEffectType type, final Consumer<Entity> effect) {
            this.applied.add(type);
        }

        @Override
        public void runAfter(final InsideBlockEffectType type, final Consumer<Entity> effect) {
            this.applied.add(type);
        }
    }

    @Test
    void waterOnlyExtinguishes() {
        for (final FluidState fluid : List.of(Fluids.WATER.defaultFluidState(), Fluids.FLOWING_WATER.getFlowing(3, false), Fluids.FLOWING_WATER.getFlowing(7, true))) {
            final Recorder recorder = new Recorder();
            fluid.entityInside(null, null, null, recorder);
            assertEquals(List.of(InsideBlockEffectType.EXTINGUISH), recorder.applied, fluid::toString);
        }
    }

    @Test
    void statesAreClassified() {
        final List<BlockState> water = List.of(
            Blocks.WATER.defaultBlockState(),
            Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 5),
            Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
            Blocks.KELP.defaultBlockState(),
            Blocks.SEAGRASS.defaultBlockState()
        );
        final List<BlockState> strict = List.of(
            Blocks.LAVA.defaultBlockState(),
            Blocks.BUBBLE_COLUMN.defaultBlockState(),
            Blocks.COBWEB.defaultBlockState(),
            Blocks.SWEET_BERRY_BUSH.defaultBlockState(),
            Blocks.NETHER_PORTAL.defaultBlockState()
        );
        final List<BlockState> none = List.of(Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState(), Blocks.OAK_STAIRS.defaultBlockState());
        water.forEach(state -> assertEquals(InsideBlockEffects.KIND_WATER, InsideBlockEffects.kindOf(state), state::toString));
        strict.forEach(state -> assertEquals(InsideBlockEffects.KIND_STRICT, InsideBlockEffects.kindOf(state), state::toString));
        none.forEach(state -> assertEquals(InsideBlockEffects.KIND_NONE, InsideBlockEffects.kindOf(state), state::toString));
        for (final BlockState state : Blocks.TRIPWIRE.getStateDefinition().getPossibleStates()) {
            assertEquals(InsideBlockEffects.KIND_TRIPWIRE, InsideBlockEffects.kindOf(state), state::toString);
        }
    }

    private static class FluidZombie extends Zombie {
        FluidZombie(final EntityType<? extends Zombie> type, final Level level) {
            super(type, level);
        }

        @Override
        public boolean collidedWithFluid(final FluidState fluidState, final BlockPos blockPos, final Vec3 from, final Vec3 to) {
            return false;
        }
    }

    private static class FireZombie extends Zombie {
        FireZombie(final EntityType<? extends Zombie> type, final Level level) {
            super(type, level);
        }

        @Override
        public void clearFire() {
        }
    }

    @Test
    void waterHookOverridesAreFound() {
        for (final Class<?> type : List.of(Zombie.class, Ravager.class, Ghast.class, Cushion.class)) {
            assertFalse(InsideBlockEffects.ENTITY_HAS_COLLIDED_WITH_FLUID.get(type), type::getName);
            assertFalse(InsideBlockEffects.overridesWaterHooks(type), type::getName);
        }
        assertTrue(InsideBlockEffects.ENTITY_HAS_COLLIDED_WITH_FLUID.get(FluidZombie.class));
        assertTrue(InsideBlockEffects.overridesWaterHooks(FluidZombie.class));
        assertFalse(InsideBlockEffects.ENTITY_HAS_COLLIDED_WITH_FLUID.get(FireZombie.class));
        assertTrue(InsideBlockEffects.overridesWaterHooks(FireZombie.class));
    }
}
