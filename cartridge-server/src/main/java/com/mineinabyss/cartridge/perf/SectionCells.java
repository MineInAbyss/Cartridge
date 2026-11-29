package com.mineinabyss.cartridge.perf;

import org.jspecify.annotations.NullMarked;

/**
 * Splits a 16 block chunk section into 64 cells of 4x4x4 blocks, one bit each, cell index {@code cx | cz << 2 | cy << 4}.
 * A cell's count is how many blocks in it match, its bit is set while the count is above 0
 */
@NullMarked
public final class SectionCells {
    private final byte[] counts = new byte[64];
    private long mask;

    public static int cellOf(final int x, final int y, final int z) {
        return (x >> 2) | ((z >> 2) << 2) | ((y >> 2) << 4);
    }

    /**
     * Section packed position as Moonrise's block counting writes it, {@code x | z << 4 | y << 8}
     */
    public static int cellOfPacked(final int position) {
        return cellOf(position & 15, (position >>> 8) & 15, (position >>> 4) & 15);
    }

    /**
     * Cells touched by the inclusive block range, coordinates relative to the section.
     * Coordinates outside 0 to 15 are clamped, a range that misses the section entirely gives 0
     */
    public static long rangeMask(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (maxX < 0 || maxY < 0 || maxZ < 0 || minX > 15 || minY > 15 || minZ > 15 || minX > maxX || minY > maxY || minZ > maxZ) {
            return 0L;
        }
        minX = Math.max(minX, 0) >> 2;
        minY = Math.max(minY, 0) >> 2;
        minZ = Math.max(minZ, 0) >> 2;
        maxX = Math.min(maxX, 15) >> 2;
        maxY = Math.min(maxY, 15) >> 2;
        maxZ = Math.min(maxZ, 15) >> 2;
        long row = ((1L << (maxX - minX + 1)) - 1) << minX;
        long layer = 0L;
        for (int cz = minZ; cz <= maxZ; cz++) {
            layer |= row << (cz << 2);
        }
        long result = 0L;
        for (int cy = minY; cy <= maxY; cy++) {
            result |= layer << (cy << 4);
        }
        return result;
    }

    public long mask() {
        return this.mask;
    }

    public void add(final int cell) {
        if (this.counts[cell]++ == 0) {
            this.mask |= 1L << cell;
        }
    }

    public void remove(final int cell) {
        if (this.counts[cell] == 0) {
            return;
        }
        if (--this.counts[cell] == 0) {
            this.mask &= ~(1L << cell);
        }
    }

    public void copyFrom(final SectionCells other) {
        System.arraycopy(other.counts, 0, this.counts, 0, 64);
        this.mask = other.mask;
    }
}
