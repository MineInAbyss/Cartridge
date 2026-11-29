package com.mineinabyss.cartridge.perf;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.NullMarked;

/**
 * Activating players bucketed into 32 block columns, so an entity finds the players whose activation box could reach it from the cells its own box touches.
 * Each player is stored in every cell its box inflated by the largest activation range overlaps.
 * Main thread only, valid between {@link #build} and the next build
 */
@NullMarked
public final class ActivationGrid {
    private static final int CELL_SHIFT = 5;

    private final Long2ObjectOpenHashMap<IntArrayList> cells = new Long2ObjectOpenHashMap<>();
    private final List<IntArrayList> pool = new ArrayList<>();
    private final List<AABB> boxes = new ArrayList<>();
    private int pooled;
    private double[] minX = new double[0];
    private double[] minY = new double[0];
    private double[] minZ = new double[0];
    private double[] maxX = new double[0];
    private double[] maxY = new double[0];
    private double[] maxZ = new double[0];
    private int count;
    private double verticalRange;

    public void build(final List<? extends Player> players, final int maxRange, final double verticalRange, final boolean ignoreSpectators) {
        this.boxes.clear();
        for (int i = 0, size = players.size(); i < size; i++) {
            final Player player = players.get(i);
            if (!ignoreSpectators || !player.isSpectator()) {
                this.boxes.add(player.getBoundingBox());
            }
        }
        this.build(this.boxes, maxRange, verticalRange);
        this.boxes.clear();
    }

    void build(final List<AABB> playerBoxes, final int maxRange, final double verticalRange) {
        this.cells.clear();
        this.pooled = 0;
        this.count = 0;
        this.verticalRange = verticalRange;
        final int size = playerBoxes.size();
        if (this.minX.length < size) {
            this.minX = new double[size];
            this.minY = new double[size];
            this.minZ = new double[size];
            this.maxX = new double[size];
            this.maxY = new double[size];
            this.maxZ = new double[size];
        }
        for (int i = 0; i < size; i++) {
            final AABB box = playerBoxes.get(i);
            final int index = this.count++;
            this.minX[index] = box.minX;
            this.minY[index] = box.minY;
            this.minZ[index] = box.minZ;
            this.maxX[index] = box.maxX;
            this.maxY[index] = box.maxY;
            this.maxZ[index] = box.maxZ;
            final int fromX = cell(box.minX - maxRange);
            final int toX = cell(box.maxX + maxRange);
            final int fromZ = cell(box.minZ - maxRange);
            final int toZ = cell(box.maxZ + maxRange);
            for (int cx = fromX; cx <= toX; cx++) {
                for (int cz = fromZ; cz <= toZ; cz++) {
                    this.cellAt(key(cx, cz)).add(index);
                }
            }
        }
    }

    public boolean isEmpty() {
        return this.count == 0;
    }

    /** Same test as intersecting the entity box with a player box inflated by range horizontally and by the vertical range */
    public boolean anyInRange(final Entity entity, final int range) {
        return this.anyInRange(entity.getBoundingBox(), range);
    }

    boolean anyInRange(final AABB box, final int range) {
        final int fromX = cell(box.minX);
        final int toX = cell(box.maxX);
        final int fromZ = cell(box.minZ);
        final int toZ = cell(box.maxZ);
        for (int cx = fromX; cx <= toX; cx++) {
            for (int cz = fromZ; cz <= toZ; cz++) {
                final IntArrayList players = this.cells.get(key(cx, cz));
                if (players == null) {
                    continue;
                }
                for (int i = 0, size = players.size(); i < size; i++) {
                    final int p = players.getInt(i);
                    if (box.minX < this.maxX[p] + range && box.maxX > this.minX[p] - range
                        && box.minY < this.maxY[p] + this.verticalRange && box.maxY > this.minY[p] - this.verticalRange
                        && box.minZ < this.maxZ[p] + range && box.maxZ > this.minZ[p] - range) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private IntArrayList cellAt(final long key) {
        IntArrayList list = this.cells.get(key);
        if (list == null) {
            if (this.pooled < this.pool.size()) {
                list = this.pool.get(this.pooled);
                list.clear();
            } else {
                list = new IntArrayList();
                this.pool.add(list);
            }
            this.pooled++;
            this.cells.put(key, list);
        }
        return list;
    }

    private static int cell(final double coord) {
        return ((int) Math.floor(coord)) >> CELL_SHIFT;
    }

    private static long key(final int cellX, final int cellZ) {
        return ((long) cellX << 32) | (cellZ & 0xFFFFFFFFL);
    }
}
