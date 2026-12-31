package com.mineinabyss.cartridge.perf;

import java.util.ArrayDeque;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Keeps the encoded sections of a chunk for a few seconds once a second player is sent it, so players who join or respawn together share one array.
 * Main thread only
 */
@NullMarked
public final class SentSectionBytes {
    static final int LIFETIME_TICKS = 100;
    static final long MAX_KEPT_BYTES = 64L * 1024 * 1024;

    private static final ArrayDeque<SentSectionBytes> KEPT = new ArrayDeque<>();
    private static long keptBytes;

    private final int createdTick;
    private byte @Nullable [] bytes;
    private Stamp @Nullable [] stamps;

    public static byte[] encode(final LevelChunk chunk, final LevelChunkSection[] sections) {
        final int tick = MinecraftServer.currentTick;
        dropExpired(tick);

        final SentSectionBytes last = chunk.cartridge$sentSections;
        final byte[] kept = last == null ? null : last.bytesFor(sections);
        if (kept != null) {
            return kept;
        }

        final SentSectionBytes next = new SentSectionBytes(tick);
        // Set before encoding, so another thread that marks the chunk unsaved meanwhile throws this entry away
        chunk.cartridge$sentSections = next;
        // The first player's bytes are not kept, most chunks are sent to nobody else
        return last == null || last.isExpired(tick)
            ? ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(sections)
            : next.keep(sections);
    }

    SentSectionBytes(final int createdTick) {
        this.createdTick = createdTick;
    }

    byte @Nullable [] bytesFor(final LevelChunkSection[] sections) {
        return this.bytes != null && matches(this.stamps, sections) ? this.bytes : null;
    }

    byte[] keep(final LevelChunkSection[] sections) {
        // Stamped before encoding, so a change made by another thread in between makes the entry outdated instead of wrong
        this.stamps = stamp(sections);
        this.bytes = ClientboundLevelChunkPacketData.cartridge$writeSectionsWithoutSizePass(sections);
        KEPT.add(this);
        keptBytes += this.bytes.length;
        final byte[] encoded = this.bytes;
        while (keptBytes > MAX_KEPT_BYTES) {
            dropOldest();
        }
        return encoded;
    }

    private boolean isExpired(final int tick) {
        return tick - this.createdTick >= LIFETIME_TICKS;
    }

    static void dropExpired(final int tick) {
        while (!KEPT.isEmpty() && KEPT.peek().isExpired(tick)) {
            dropOldest();
        }
    }

    private static void dropOldest() {
        final SentSectionBytes oldest = KEPT.remove();
        keptBytes -= oldest.bytes.length;
        oldest.bytes = null;
        oldest.stamps = null;
    }

    private static Stamp[] stamp(final LevelChunkSection[] sections) {
        final Stamp[] stamps = new Stamp[sections.length];
        for (int i = 0; i < sections.length; ++i) {
            stamps[i] = Stamp.of(sections[i]);
        }
        return stamps;
    }

    private static boolean matches(final Stamp[] stamps, final LevelChunkSection[] sections) {
        if (stamps.length != sections.length) {
            return false;
        }
        for (int i = 0; i < sections.length; ++i) {
            if (!stamps[i].matches(sections[i])) {
                return false;
            }
        }
        return true;
    }

    private record Stamp(
        PalettedContainer<BlockState> states, PalettedContainer.Data<BlockState> statesData, int statesCount,
        PalettedContainer<Holder<Biome>> biomes, PalettedContainer.Data<Holder<Biome>> biomesData, int biomesCount
    ) {
        private static Stamp of(final LevelChunkSection section) {
            final PalettedContainer<BlockState> states = section.getStates();
            final PalettedContainer<Holder<Biome>> biomes = biomes(section);
            return new Stamp(states, states.data, states.cartridge$modCount, biomes, biomes.data, biomes.cartridge$modCount);
        }

        private boolean matches(final LevelChunkSection section) {
            return section.getStates() == this.states && this.states.data == this.statesData && this.states.cartridge$modCount == this.statesCount
                && section.getBiomes() == this.biomes && this.biomes.data == this.biomesData && this.biomes.cartridge$modCount == this.biomesCount;
        }

        private static PalettedContainer<Holder<Biome>> biomes(final LevelChunkSection section) {
            return (PalettedContainer<Holder<Biome>>) section.getBiomes();
        }
    }
}
