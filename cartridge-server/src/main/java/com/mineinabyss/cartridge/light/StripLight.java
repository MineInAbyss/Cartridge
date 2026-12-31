package com.mineinabyss.cartridge.light;

import ca.spottedleaf.moonrise.common.util.CoordinateUtils;
import ca.spottedleaf.moonrise.patches.starlight.util.SaveUtil;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Sky light of one world when the strips above count as its ceiling.
 * The light engine sees bedrock in the top block of every column whose daylight is blocked further up.
 * The open air in those columns also works as a light source of {@link #sourceLevel}, which fades back to full daylight further down
 */
@NullMarked
public final class StripLight {
    public static final StripLight NONE = new StripLight(Long2ObjectMaps.emptyMap(), 0, new byte[]{0}, false);

    private final Long2ObjectMap<Roof> roofs;
    private final int minY;
    private final byte[] sourceLevels;
    private final boolean hasSources;
    private final boolean roofsForClients;
    private final int lowestUnevenSection;
    private final int settingsHash;

    /**
     * @param sourceLevels level of open air in shaded columns, one per block from minY up
     */
    private StripLight(final Long2ObjectMap<Roof> roofs, final int minY, final byte[] sourceLevels, final boolean roofsForClients) {
        this.roofs = roofs;
        this.minY = minY;
        this.sourceLevels = sourceLevels;
        this.hasSources = sourceLevels[0] > 0;
        this.roofsForClients = roofsForClients;
        this.settingsHash = Arrays.hashCode(sourceLevels);

        int lowestUneven = sourceLevels.length - 1;
        for (int i = sourceLevels.length - 2; i > 0; i--) {
            if (sourceLevels[i] != sourceLevels[i - 1]) lowestUneven = i;
        }
        this.lowestUnevenSection = lowestUneven >> 4;
    }

    static StripLight create(final Long2ObjectOpenHashMap<short[]> daylight, final int minY, final byte[] sourceLevels, final boolean roofsForClients) {
        final Long2ObjectOpenHashMap<Roof> roofs = new Long2ObjectOpenHashMap<>(daylight.size());
        final Roof closed = new Roof(StripMap.BLOCKED);
        daylight.long2ObjectEntrySet().fastForEach(entry ->
            roofs.put(entry.getLongKey(), entry.getValue() == StripMap.BLOCKED ? closed : new Roof(entry.getValue()))
        );
        return new StripLight(roofs, minY, sourceLevels, roofsForClients);
    }

    public int shadedChunks() {
        return this.roofs.size();
    }

    public boolean hasSources() {
        return this.hasSources;
    }

    public int sourceLevel(final int y) {
        return this.sourceLevels[Math.clamp(y - this.minY, 0, this.sourceLevels.length - 1)];
    }

    public boolean isShaded(final int blockX, final int blockZ) {
        final Roof roof = this.roofs.get(CoordinateUtils.getChunkKey(blockX >> 4, blockZ >> 4));
        return roof != null && StripMap.isShaded(roof.daylight, blockX & 15, blockZ & 15);
    }

    public boolean isNearShade(final int chunkX, final int chunkZ) {
        if (this.roofs.isEmpty()) return false;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (this.roofs.containsKey(CoordinateUtils.getChunkKey(chunkX + dx, chunkZ + dz))) return true;
            }
        }
        return false;
    }

    /**
     * Saved with the light of a chunk, a chunk saved under another version is relit when it loads.
     * Shade reaches into neighbours, so they are part of it
     */
    public int version(final int chunkX, final int chunkZ) {
        if (!this.isNearShade(chunkX, chunkZ)) return SaveUtil.STARLIGHT_LIGHT_VERSION;
        int hash = this.settingsHash;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                final Roof roof = this.roofs.get(CoordinateUtils.getChunkKey(chunkX + dx, chunkZ + dz));
                hash = 31 * hash + (roof == null ? 0 : roof.hash);
            }
        }
        return HashCommon.mix(hash) | 1 << 30;
    }

    public LevelChunkSection @Nullable [] withRoof(final int chunkX, final int chunkZ, final LevelChunkSection @Nullable [] sections) {
        final Roof roof = sections == null ? null : this.roofs.get(CoordinateUtils.getChunkKey(chunkX, chunkZ));
        if (roof == null) return sections;
        final LevelChunkSection[] roofed = sections.clone();
        roofed[roofed.length - 1] = roof.cover(sections[sections.length - 1]);
        return roofed;
    }

    /**
     * @return the sections to send to clients, the last one is a {@link ClientRoof} when the chunk has shaded columns and never had blocks in its top section since it loaded
     */
    public LevelChunkSection[] withClientRoof(final LevelChunk chunk) {
        final LevelChunkSection[] sections = chunk.getSections();
        if (!this.hasClientRoof(chunk)) return sections;
        final LevelChunkSection[] roofed = sections.clone();
        final int top = roofed.length - 1;
        roofed[top] = new ClientRoof(this.roofForClients(chunk.getPos()).forClients(), (PalettedContainer<Holder<Biome>>) sections[top].getBiomes());
        return roofed;
    }

    public boolean hasClientRoof(final ChunkAccess chunk) {
        return this.canHaveClientRoof(chunk.getPos())
            && chunk.getSections()[chunk.getSectionsCount() - 1].hasOnlyAir()
            && !(chunk instanceof final LevelChunk loaded && loaded.cartridge$topSectionEdited)
            && !(chunk instanceof final ImposterProtoChunk imposter && imposter.getWrapped().cartridge$topSectionEdited);
    }

    public boolean canHaveClientRoof(final ChunkPos pos) {
        return this.roofForClients(pos) != null;
    }

    boolean hasSameClientRoof(final StripLight other, final ChunkPos pos) {
        final Roof roof = this.roofForClients(pos);
        final Roof otherRoof = other.roofForClients(pos);
        return roof == null || otherRoof == null ? roof == otherRoof : Arrays.equals(roof.daylight, otherRoof.daylight);
    }

    private @Nullable Roof roofForClients(final ChunkPos pos) {
        return this.roofsForClients ? this.roofs.get(CoordinateUtils.getChunkKey(pos)) : null;
    }

    /**
     * Empty sections copy the light of the lowest block layer above them, so the ones where the source level changes must not count as empty
     */
    public @Nullable Boolean[] withUnevenSections(final int chunkX, final int chunkZ, final @Nullable Boolean[] emptySections) {
        if (!this.roofs.containsKey(CoordinateUtils.getChunkKey(chunkX, chunkZ))) return emptySections;
        final @Nullable Boolean[] sections = emptySections.clone();
        Arrays.fill(sections, this.lowestUnevenSection, sections.length, Boolean.FALSE);
        return sections;
    }

    private static final class Roof {
        private final short[] daylight;
        private final int hash;
        private volatile @Nullable LevelChunkSection overAir;
        private volatile @Nullable PalettedContainer<BlockState> forClients;

        private Roof(final short[] daylight) {
            this.daylight = daylight;
            this.hash = Arrays.hashCode(daylight);
        }

        private PalettedContainer<BlockState> forClients() {
            PalettedContainer<BlockState> cached = this.forClients;
            if (cached == null) this.forClients = cached = ClientRoof.blocks(this.daylight);
            return cached;
        }

        private LevelChunkSection cover(final LevelChunkSection section) {
            if (!section.hasOnlyAir()) return this.addTo(section);
            LevelChunkSection cached = this.overAir;
            if (cached == null) this.overAir = cached = this.addTo(section);
            return cached;
        }

        private LevelChunkSection addTo(final LevelChunkSection section) {
            final LevelChunkSection covered = section.copy();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (StripMap.isShaded(this.daylight, x, z)) covered.setBlockState(x, 15, z, Blocks.BEDROCK.defaultBlockState(), false);
                }
            }
            return covered;
        }
    }
}
