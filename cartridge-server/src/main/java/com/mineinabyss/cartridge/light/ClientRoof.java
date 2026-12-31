package com.mineinabyss.cartridge.light;

import io.papermc.paper.FeatureHooks;
import io.papermc.paper.antixray.ChunkPacketInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Empty top section of a chunk as clients get it, with a roof over the shaded columns that they never treat as blocks.
 * Without it their light engine gives those columns open sky whenever a block in them changes.
 * Clients look for the end of the sky once, when they read a chunk, and after that only when a block changes that high up.
 * So this claims to hold one block, a marker, and {@link #removeMarker} takes it away again.
 * That leaves a block count of 0, which makes clients see only air here while they still remember where the sky ended
 */
@NullMarked
public final class ClientRoof extends LevelChunkSection {
    private static final BlockState MARKER = Blocks.STRUCTURE_VOID.defaultBlockState();
    // Blocks light, and has no model of its own in case a block placed in the section brings the roof back until the chunk is sent again
    private static final BlockState ROOF = Blocks.SHULKER_BOX.defaultBlockState();

    ClientRoof(final PalettedContainer<BlockState> roof, final PalettedContainer<Holder<Biome>> biomes) {
        super(roof, biomes);
    }

    static PalettedContainer<BlockState> blocks(final short[] daylight) {
        final PalettedContainer<BlockState> blocks = FeatureHooks.emptyPalettedBlockContainer();
        blocks.set(0, 0, 0, MARKER);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (StripMap.isShaded(daylight, x, z)) blocks.set(x, 15, z, ROOF);
            }
        }
        return blocks;
    }

    public static ClientboundBlockUpdatePacket removeMarker(final LevelChunk chunk) {
        final BlockPos marker = new BlockPos(chunk.getPos().getMinBlockX(), chunk.getMaxY() - 15, chunk.getPos().getMinBlockZ());
        return new ClientboundBlockUpdatePacket(marker, Blocks.AIR.defaultBlockState());
    }

    @Override
    public void recalcBlockCounts() {
    }

    @Override
    public void write(final FriendlyByteBuf buffer, final @Nullable ChunkPacketInfo<BlockState> chunkPacketInfo, final int chunkSectionIndex) {
        buffer.writeShort(1);
        buffer.writeShort(0);
        this.getStates().write(buffer, chunkPacketInfo, chunkSectionIndex);
        ((PalettedContainer<Holder<Biome>>) this.getBiomes()).write(buffer, null, chunkSectionIndex);
    }
}
