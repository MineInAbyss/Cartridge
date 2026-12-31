package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@AllFeatures
class SentSectionBytesTest {
    private int tickBefore;
    private LevelChunkSection[] sections;
    private LevelChunk chunk;

    @BeforeEach
    void setUp() {
        this.tickBefore = MinecraftServer.currentTick;
        MinecraftServer.currentTick = 1000;
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        this.sections = new LevelChunkSection[]{new LevelChunkSection(factory), new LevelChunkSection(factory)};
        this.sections[1].setBlockState(1, 2, 3, Blocks.STONE.defaultBlockState());
        this.chunk = mock(LevelChunk.class);
        when(this.chunk.getSections()).thenReturn(this.sections);
    }

    @AfterEach
    void tearDown() {
        SentSectionBytes.dropExpired(MinecraftServer.currentTick + SentSectionBytes.LIFETIME_TICKS);
        MinecraftServer.currentTick = this.tickBefore;
    }

    private byte[] fresh() {
        return ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(this.sections);
    }

    private byte[] encode() {
        final byte[] bytes = SentSectionBytes.encode(this.chunk, this.sections);
        assertArrayEquals(this.fresh(), bytes);
        return bytes;
    }

    @Test
    void bytesAreSharedFromTheSecondSendOn() {
        final byte[] first = this.encode();
        final byte[] second = this.encode();
        assertNotSame(first, second);
        assertSame(second, this.encode());
        assertSame(second, this.encode());
    }

    @Test
    void blockAndBiomeChangesAreEncodedAgain() {
        this.encode();
        final byte[] before = this.encode();

        this.sections[0].setBlockState(4, 5, 6, Blocks.GOLD_BLOCK.defaultBlockState());
        final byte[] afterBlock = this.encode();
        assertNotSame(before, afterBlock);
        assertSame(afterBlock, this.encode());

        final Holder<Biome> current = this.sections[1].getNoiseBiome(0, 0, 0);
        final Holder<Biome> other = RegistryHelper.registryAccess().lookupOrThrow(Registries.BIOME).listElements()
            .filter(biome -> !biome.equals(current)).findFirst().orElseThrow();
        this.sections[1].setNoiseBiome(0, 0, 0, other);
        assertNotSame(afterBlock, this.encode());
    }

    @Test
    void replacedSectionIsEncodedAgain() {
        this.encode();
        final byte[] before = this.encode();
        this.sections[1] = this.sections[1].copy();
        assertNotSame(before, this.encode());
    }

    @Test
    void bytesAreDroppedAfterTheirLifetime() {
        this.encode();
        final byte[] before = this.encode();
        final SentSectionBytes entry = this.chunk.cartridge$sentSections;

        MinecraftServer.currentTick += SentSectionBytes.LIFETIME_TICKS - 1;
        assertSame(before, this.encode());
        MinecraftServer.currentTick++;
        assertNotSame(before, this.encode());
        assertNull(entry.bytesFor(this.sections));
    }
}
