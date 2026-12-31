package com.mineinabyss.cartridge.light;

import io.netty.buffer.Unpooled;
import java.util.Arrays;
import net.minecraft.core.Holder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.ticks.ProtoChunkTicks;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@AllFeatures
class ClientRoofTest {
    @Test
    void clientsRememberTheRoofOfASectionThatHoldsOnlyAir() {
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        final LevelChunkSection bottom = new LevelChunkSection(factory);
        bottom.setBlockState(3, 4, 5, Blocks.STONE.defaultBlockState());
        final short[] daylight = new short[16];
        Arrays.fill(daylight, (short) 0xFF00);
        final LevelChunkSection sent = new ClientRoof(ClientRoof.blocks(daylight), (PalettedContainer<Holder<Biome>>) new LevelChunkSection(factory).getBiomes());

        final FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        sent.write(buffer);
        assertEquals(sent.getSerializedSize(), buffer.readableBytes());
        final LevelChunkSection top = new LevelChunkSection(factory);
        top.read(buffer);
        assertFalse(top.hasOnlyAir());

        final LevelHeightAccessor height = LevelHeightAccessor.create(0, 32);
        final ProtoChunk chunk = new ProtoChunk(ChunkPos.ZERO, UpgradeData.EMPTY, new LevelChunkSection[]{bottom, top}, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), height, factory, null);
        final ChunkSkyLightSources sources = new ChunkSkyLightSources(height);
        sources.fillFrom(chunk);
        top.setBlockState(0, 0, 0, Blocks.AIR.defaultBlockState());

        assertTrue(top.hasOnlyAir());
        assertEquals(32, sources.getLowestSourceY(3, 5));
        assertEquals(Integer.MIN_VALUE, sources.getLowestSourceY(8, 5));
    }
}
