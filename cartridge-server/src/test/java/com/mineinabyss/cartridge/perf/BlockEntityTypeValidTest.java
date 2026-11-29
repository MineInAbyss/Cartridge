package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@AllFeatures
class BlockEntityTypeValidTest {

    @AfterEach
    void reset() {
        BlockEntityTicking.gateEnabled = false;
    }

    @Test
    void fastCheckMatchesValidBlocksForEveryStateAndType() {
        BlockEntityTicking.gateEnabled = true;
        int checked = 0;
        for (final BlockEntityType<?> type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            for (final BlockState state : Block.BLOCK_STATE_REGISTRY) {
                assertEquals(type.validBlocks.contains(state.getBlock()), type.isValid(state), () -> type + " " + state);
                checked++;
            }
        }
        assertEquals(BuiltInRegistries.BLOCK_ENTITY_TYPE.size() * Block.BLOCK_STATE_REGISTRY.size(), checked);
    }
}
