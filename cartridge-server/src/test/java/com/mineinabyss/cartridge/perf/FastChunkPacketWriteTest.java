package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@AllFeatures
class FastChunkPacketWriteTest {

    @TempDir
    Path configDir;

    @AfterEach
    void resetConfig() throws IOException, InvalidConfigurationException {
        this.setFastWrite(false);
    }

    private void setFastWrite(final boolean enabled) throws IOException, InvalidConfigurationException {
        Files.writeString(this.configDir.resolve("cartridge-global.yml"), "performance:\n  fastChunkPacketWrite: " + enabled + "\n");
        CartridgeGlobalConfig.init(this.configDir);
    }

    @Test
    void sectionBytesMatchThePreSizedPath() throws IOException, InvalidConfigurationException {
        final LevelChunkSection[] sections = sections();

        this.setFastWrite(false);
        int size = 0;
        for (final LevelChunkSection section : sections) {
            size += section.getSerializedSize();
        }
        final byte[] expected = new byte[size];
        final FriendlyByteBuf preSized = new FriendlyByteBuf(Unpooled.wrappedBuffer(expected));
        preSized.writerIndex(0);
        for (int i = 0; i < sections.length; i++) {
            sections[i].write(preSized, null, i);
        }
        assertTrue(preSized.writerIndex() == expected.length);

        this.setFastWrite(true);
        assertArrayEquals(expected, ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(sections));
        assertArrayEquals(expected, ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(sections));
        assertArrayEquals(new byte[0], ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(new LevelChunkSection[0]));
    }

    @Test
    void bulkLongWritesMatchSingleWrites() {
        final Random random = new Random(1);
        for (final int length : new int[] {0, 1, 2, 7, 64, 256, 342, 1024}) {
            final long[] longs = random.longs(length).toArray();

            final ByteBuf expected = Unpooled.buffer();
            expected.writeByte(42);
            for (final long value : longs) {
                expected.writeLong(value);
            }

            final ByteBuf growing = Unpooled.buffer(1);
            growing.writeByte(42);
            assertTrue(FriendlyByteBuf.cartridge$writeLongsBulk(growing, longs));
            assertTrue(expected.equals(growing));

            final ByteBuf pooled = PooledByteBufAllocator.DEFAULT.heapBuffer(16);
            try {
                pooled.writeByte(42);
                assertTrue(FriendlyByteBuf.cartridge$writeLongsBulk(new FriendlyByteBuf(pooled), longs));
                assertTrue(expected.equals(pooled));
            } finally {
                pooled.release();
            }

            final byte[] backing = new byte[3 + 1 + length * 8];
            final ByteBuf slice = Unpooled.wrappedBuffer(backing).slice(3, backing.length - 3);
            slice.writerIndex(0);
            slice.writeByte(42);
            assertTrue(FriendlyByteBuf.cartridge$writeLongsBulk(slice, longs));
            assertTrue(expected.equals(slice));
        }

        final long[] some = {1L, -2L};
        final ByteBuf direct = Unpooled.directBuffer();
        try {
            assertFalse(FriendlyByteBuf.cartridge$writeLongsBulk(direct, some));
            assertTrue(direct.writerIndex() == 0);
        } finally {
            direct.release();
        }
        @SuppressWarnings("deprecation")
        final ByteBuf swapped = Unpooled.buffer().order(ByteOrder.LITTLE_ENDIAN);
        assertFalse(FriendlyByteBuf.cartridge$writeLongsBulk(swapped, some));
        assertTrue(swapped.writerIndex() == 0);
    }

    private static LevelChunkSection[] sections() {
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        final List<BlockState> states = new ArrayList<>();
        for (final BlockState state : Block.BLOCK_STATE_REGISTRY) {
            if (!state.isAir()) {
                states.add(state);
            }
            if (states.size() >= 600) {
                break;
            }
        }
        final List<Holder.Reference<Biome>> biomes = RegistryHelper.registryAccess().lookupOrThrow(Registries.BIOME).listElements().toList();

        final List<LevelChunkSection> sections = new ArrayList<>();
        sections.add(new LevelChunkSection(factory));
        // Distinct state counts that land on every palette size, 1 is the single value palette and 600 the global one
        final int[] stateCounts = {1, 2, 3, 16, 17, 200, 256, 257, 600};
        // 1 is the single value biome palette, more than 8 needs the global one
        final int[] biomeCounts = {1, 2, 5, 8, 9, Math.min(40, biomes.size())};
        for (int i = 0; i < stateCounts.length; i++) {
            final LevelChunkSection section = new LevelChunkSection(factory);
            fill(section, states.subList(0, stateCounts[i]), biomes.subList(0, biomeCounts[i % biomeCounts.length]));
            sections.add(section);
        }
        final LevelChunkSection fluids = new LevelChunkSection(factory);
        fill(fluids, List.of(Blocks.WATER.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.LAVA.defaultBlockState()), biomes.subList(0, 1));
        sections.add(fluids);
        final LevelChunkSection sparse = new LevelChunkSection(factory);
        sparse.setBlockState(3, 4, 5, Blocks.DIAMOND_ORE.defaultBlockState());
        sections.add(sparse);
        return sections.toArray(LevelChunkSection[]::new);
    }

    @SuppressWarnings("unchecked")
    private static void fill(final LevelChunkSection section, final List<BlockState> states, final List<? extends Holder<Biome>> biomes) {
        int i = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    section.setBlockState(x, y, z, states.get(i++ % states.size()), false);
                }
            }
        }
        final PalettedContainer<Holder<Biome>> biomeContainer = (PalettedContainer<Holder<Biome>>) section.getBiomes();
        int b = 0;
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                for (int x = 0; x < 4; x++) {
                    biomeContainer.getAndSetUnchecked(x, y, z, biomes.get(b++ % biomes.size()));
                }
            }
        }
    }
}
