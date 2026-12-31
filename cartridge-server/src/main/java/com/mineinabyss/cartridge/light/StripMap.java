package com.mineinabyss.cartridge.light;

import ca.spottedleaf.moonrise.common.util.CoordinateUtils;
import ca.spottedleaf.moonrise.patches.starlight.blockstate.StarlightAbstractBlockState;
import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.NullMarked;

/**
 * File with the columns whose daylight the strip directly above lets through, made from the region files of the world.
 * Each chunk holds 16 rows by z with one bit per x, set where daylight comes in.
 * Chunks that get all of their daylight are left out
 */
@NullMarked
public final class StripMap {
    static final short[] BLOCKED = new short[16];
    private static final short[] OPEN = new short[16];
    private static final int FORMAT = 2;
    private static final byte KIND_BLOCKED = 0;
    private static final byte KIND_MIXED = 1;
    private static final int EXTERNAL_CHUNK = 0x80;

    static {
        Arrays.fill(OPEN, (short) -1);
    }

    private StripMap() {
    }

    public record Scan(int chunks, int shaded, int unreadable) {
    }

    static boolean isShaded(final short[] daylight, final int x, final int z) {
        return (daylight[z] >> x & 1) == 0;
    }

    static Long2ObjectOpenHashMap<short[]> load(final Path file) throws IOException {
        final Long2ObjectOpenHashMap<short[]> daylight = new Long2ObjectOpenHashMap<>();
        try (final DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != FORMAT) throw new IOException(file + " has an unknown format, make it again with /cartridge light scan");
            for (int remaining = in.readInt(); remaining > 0; remaining--) {
                final long key = CoordinateUtils.getChunkKey(in.readInt(), in.readInt());
                daylight.put(key, readRows(in));
            }
        }
        return daylight;
    }

    private static short[] readRows(final DataInputStream in) throws IOException {
        if (in.readByte() == KIND_BLOCKED) return BLOCKED;
        final short[] rows = new short[16];
        for (int z = 0; z < 16; z++) rows[z] = in.readShort();
        return rows;
    }

    private static void writeRows(final DataOutputStream out, final short[] rows) throws IOException {
        if (rows == BLOCKED) {
            out.writeByte(KIND_BLOCKED);
            return;
        }
        out.writeByte(KIND_MIXED);
        for (final short row : rows) out.writeShort(row);
    }

    private static short[] shared(final short[] rows) {
        if (Arrays.equals(rows, BLOCKED)) return BLOCKED;
        return Arrays.equals(rows, OPEN) ? OPEN : rows;
    }

    static Scan scan(final Path regionFolder, final Path file, final CartridgeGlobalConfig.StripLighting config, final int minSection, final int maxSection) throws IOException {
        final Long2ObjectOpenHashMap<short[]> columns = new Long2ObjectOpenHashMap<>();
        final List<Path> regions;
        try (final Stream<Path> files = Files.list(regionFolder)) {
            regions = files.filter(path -> path.toString().endsWith(".mca")).toList();
        }

        final RegionReader reader = new RegionReader(minSection, maxSection, new AtomicInteger(), new ConcurrentHashMap<>());
        try (final ForkJoinPool pool = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() / 2))) {
            pool.submit(() -> regions.parallelStream().forEach(region -> {
                final Long2ObjectOpenHashMap<short[]> read = reader.read(region);
                synchronized (columns) {
                    columns.putAll(read);
                }
            })).join();
        }

        return new Scan(columns.size(), write(file, columns, config), reader.unreadable.get());
    }

    private static int write(final Path file, final Long2ObjectOpenHashMap<short[]> columns, final CartridgeGlobalConfig.StripLighting config) throws IOException {
        final int chunksToStripAbove = config.stripWidth() / 16;
        final Long2ObjectOpenHashMap<short[]> daylight = new Long2ObjectOpenHashMap<>();
        for (final long key : columns.keySet()) {
            final int chunkX = CoordinateUtils.getChunkX(key);
            final int strip = Math.floorDiv(chunkX * 16 + config.stripWidth() / 2, config.stripWidth());
            if (strip <= config.firstStrip() || strip > config.lastStrip()) continue;
            final short[] rows = columns.getOrDefault(CoordinateUtils.getChunkKey(chunkX - chunksToStripAbove, CoordinateUtils.getChunkZ(key)), BLOCKED);
            if (rows != OPEN) daylight.put(key, rows);
        }

        final Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try (final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary), 1 << 16))) {
            out.writeInt(FORMAT);
            out.writeInt(daylight.size());
            for (final Map.Entry<Long, short[]> entry : daylight.long2ObjectEntrySet()) {
                out.writeInt(CoordinateUtils.getChunkX(entry.getKey()));
                out.writeInt(CoordinateUtils.getChunkZ(entry.getKey()));
                writeRows(out, entry.getValue());
            }
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        return daylight.size();
    }

    private record RegionReader(int minSection, int maxSection, AtomicInteger unreadable, Map<Tag, Boolean> blocking) {
        private static final int CHUNKS = 1024;
        private static final int SECTOR = 4096;

        private Long2ObjectOpenHashMap<short[]> read(final Path path) {
            final Long2ObjectOpenHashMap<short[]> columns = new Long2ObjectOpenHashMap<>();
            try (final RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
                if (file.length() < 2 * SECTOR) return columns;
                final byte[] header = new byte[SECTOR];
                file.readFully(header);
                final IntBuffer locations = ByteBuffer.wrap(header).asIntBuffer();
                for (int i = 0; i < CHUNKS; i++) {
                    if (locations.get(i) == 0) continue;
                    try {
                        final CompoundTag chunk = this.readChunk(path, file, (long) (locations.get(i) >>> 8) * SECTOR, i);
                        columns.put(CoordinateUtils.getChunkKey(chunk.getIntOr("xPos", 0), chunk.getIntOr("zPos", 0)), this.openColumns(chunk));
                    } catch (final IOException | RuntimeException e) {
                        this.unreadable.incrementAndGet();
                    }
                }
            } catch (final IOException e) {
                this.unreadable.addAndGet(CHUNKS);
            }
            return columns;
        }

        private CompoundTag readChunk(final Path path, final RandomAccessFile file, final long offset, final int index) throws IOException {
            file.seek(offset);
            final int length = file.readInt();
            final int type = file.readUnsignedByte();
            final RegionFileVersion compression = RegionFileVersion.fromId(type & ~EXTERNAL_CHUNK);
            if (compression == null) throw new IOException("Unknown compression " + type);

            final byte[] data;
            if ((type & EXTERNAL_CHUNK) != 0) {
                final String[] name = path.getFileName().toString().split("\\.");
                final int chunkX = (Integer.parseInt(name[1]) << 5) + (index & 31);
                final int chunkZ = (Integer.parseInt(name[2]) << 5) + (index >> 5);
                data = Files.readAllBytes(path.resolveSibling("c." + chunkX + "." + chunkZ + ".mcc"));
            } else {
                if (length < 1 || offset + length > file.length()) throw new IOException("Chunk is outside the file");
                data = new byte[length - 1];
                file.readFully(data);
            }
            try (final InputStream in = compression.wrap(new ByteArrayInputStream(data))) {
                return NbtIo.read(new DataInputStream(new BufferedInputStream(in)));
            }
        }

        private short[] openColumns(final CompoundTag chunk) {
            final short[] open = OPEN.clone();
            for (final Tag tag : chunk.getListOrEmpty("sections")) {
                final CompoundTag section = (CompoundTag) tag;
                final int y = section.getByteOr("Y", Byte.MIN_VALUE);
                if (y < this.minSection || y > this.maxSection) continue;
                final CompoundTag blocks = section.getCompoundOrEmpty("block_states");
                if (!this.closeColumns(open, blocks.getListOrEmpty("palette"), blocks.getLongArray("data").orElse(new long[0]))) return BLOCKED;
            }
            return shared(open);
        }

        /**
         * @return false when no column can still be open
         */
        private boolean closeColumns(final short[] open, final ListTag palette, final long[] data) {
            final boolean[] blocking = new boolean[palette.size()];
            int count = 0;
            for (int i = 0; i < blocking.length; i++) {
                blocking[i] = this.blocking.computeIfAbsent(palette.get(i), RegionReader::blocksDaylight);
                if (blocking[i]) count++;
            }
            if (count == 0) return true;
            if (count == blocking.length) return false;

            final int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(blocking.length - 1));
            final int perLong = Long.SIZE / bits;
            final long mask = (1L << bits) - 1;
            for (int block = 0; block < 4096; block++) {
                if (blocking[(int) (data[block / perLong] >>> block % perLong * bits & mask)]) {
                    open[block >> 4 & 15] &= (short) ~(1 << (block & 15));
                }
            }
            return true;
        }

        private static boolean blocksDaylight(final Tag tag) {
            final BlockState state = BlockState.CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null);
            if (state == null) return false;
            if (state.getLightDampening() > 0) return true;
            return ((StarlightAbstractBlockState) state).starlight$isConditionallyFullOpaque()
                && (Shapes.faceShapeOccludes(Shapes.empty(), state.getFaceOcclusionShape(Direction.UP)) || Shapes.faceShapeOccludes(Shapes.empty(), state.getFaceOcclusionShape(Direction.DOWN)));
        }
    }
}
