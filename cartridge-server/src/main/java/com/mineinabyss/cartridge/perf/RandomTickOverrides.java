package com.mineinabyss.cartridge.perf;

import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Takes configured blocks out of random ticking for the whole run.
 * Chunk sections count and list their randomly ticking blocks when they load, so the set is applied once before any world loads and a reload cannot change it
 */
@NullMarked
public final class RandomTickOverrides {
    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static @Nullable List<String> applied;

    private RandomTickOverrides() {
    }

    public static void apply(final List<String> blocks) {
        if (applied != null) {
            if (!applied.equals(blocks)) {
                LOGGER.warn("performance.noRandomTickBlocks changed from {} to {}, restart the server to apply it", applied, blocks);
            }
            return;
        }
        applied = List.copyOf(blocks);
        for (final String key : blocks) {
            final Identifier id = Identifier.tryParse(key);
            final Optional<Block> block = id == null ? Optional.empty() : BuiltInRegistries.BLOCK.getOptional(id);
            if (block.isEmpty()) {
                LOGGER.warn("Unknown block {} in performance.noRandomTickBlocks", key);
                continue;
            }
            for (final BlockState state : block.get().getStateDefinition().getPossibleStates()) {
                state.cartridge$disableRandomTicking();
            }
        }
        if (!blocks.isEmpty()) {
            LOGGER.info("Random ticking disabled for {}", blocks);
        }
    }
}
