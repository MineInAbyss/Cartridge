package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class PaletteModCountTest {

    private static LevelChunkSection newSection() {
        return new LevelChunkSection(PalettedContainerFactory.create(RegistryHelper.registryAccess()));
    }

    @Test
    void setBlockStateChangesModCount() {
        final LevelChunkSection section = newSection();
        final PalettedContainer<BlockState> states = section.getStates();
        int before = states.cartridge$modCount;
        section.setBlockState(1, 2, 3, Blocks.FURNACE.defaultBlockState());
        assertNotEquals(before, states.cartridge$modCount);
        before = states.cartridge$modCount;
        section.setBlockState(1, 2, 3, Blocks.STONE.defaultBlockState());
        assertNotEquals(before, states.cartridge$modCount);
    }

    @Test
    void resizeChangesModCountAndData() {
        final LevelChunkSection section = newSection();
        final PalettedContainer<BlockState> states = section.getStates();
        int index = 0;
        int resizes = 0;
        for (final Block block : BuiltInRegistries.BLOCK) {
            if (index >= 40) break;
            final PalettedContainer.Data<BlockState> dataBefore = states.data;
            final int before = states.cartridge$modCount;
            section.setBlockState(index & 15, index >> 4, 0, block.defaultBlockState());
            assertNotEquals(before, states.cartridge$modCount, block::toString);
            if (states.data != dataBefore) resizes++;
            index++;
        }
        assertNotEquals(0, resizes, "more than 16 states must resize the palette");
    }

    @Test
    void copiedSectionFailsIdentity() {
        final LevelChunkSection section = newSection();
        section.setBlockState(0, 0, 0, Blocks.FURNACE.defaultBlockState());
        final LevelChunkSection copy = section.copy();
        assertNotSame(section, copy);
        assertNotSame(section.getStates(), copy.getStates());
        assertNotSame(section.getStates().data, copy.getStates().data);
        assertEquals(section.getBlockState(0, 0, 0), copy.getBlockState(0, 0, 0));
    }
}
