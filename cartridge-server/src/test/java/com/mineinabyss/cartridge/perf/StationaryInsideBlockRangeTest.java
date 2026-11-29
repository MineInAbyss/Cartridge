package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

// Checks the bound Entity.cartridge$noInsideEffectsAlong uses without its one block margin for moves under the walk's 1.0E-5 threshold
class StationaryInsideBlockRangeTest {

    @Test
    void stationaryWalkStaysInsideUndeflatedBoxes() {
        final Random random = new Random(12);
        for (int i = 0; i < 200_000; i++) {
            final double width = 0.1 + random.nextDouble() * 3.0;
            final double height = 0.1 + random.nextDouble() * 3.0;
            final Vec3 from = new Vec3(coordinate(random), coordinate(random), coordinate(random));
            final double scale = random.nextInt(4) == 0 ? 0.0 : 0.99E-5 / Math.sqrt(3.0) * random.nextDouble();
            final Vec3 to = from.add((random.nextDouble() * 2 - 1) * scale, (random.nextDouble() * 2 - 1) * scale, (random.nextDouble() * 2 - 1) * scale);
            assertTrue(to.subtract(from).lengthSqr() < Mth.square(1.0E-5F));

            final AABB fromBox = box(from, width, height);
            final AABB toBox = box(to, width, height);
            final int minX = Mth.floor(Math.min(fromBox.minX, toBox.minX)), minY = Mth.floor(Math.min(fromBox.minY, toBox.minY)), minZ = Mth.floor(Math.min(fromBox.minZ, toBox.minZ));
            final int maxX = Mth.floor(Math.max(fromBox.maxX, toBox.maxX)), maxY = Mth.floor(Math.max(fromBox.maxY, toBox.maxY)), maxZ = Mth.floor(Math.max(fromBox.maxZ, toBox.maxZ));

            final Vec3 delta = to.subtract(from);
            final boolean axisSplit = random.nextBoolean() && delta.lengthSqr() > 0.0;
            if (axisSplit) {
                Vec3 pos = from;
                for (final Direction.Axis axis : Direction.axisStepOrder(delta)) {
                    final double axisMove = delta.get(axis);
                    if (axisMove != 0.0) {
                        final Vec3 next = pos.relative(axis.getPositive(), axisMove);
                        walk(pos, next, width, height, minX, minY, minZ, maxX, maxY, maxZ);
                        pos = next;
                    }
                }
            } else {
                walk(from, to, width, height, minX, minY, minZ, maxX, maxY, maxZ);
            }
        }
    }

    private static void walk(final Vec3 from, final Vec3 to, final double width, final double height,
                             final int minX, final int minY, final int minZ, final int maxX, final int maxY, final int maxZ) {
        BlockGetter.forEachBlockIntersectedBetween(from, to, box(to, width, height).deflate(1.0E-5F), (pos, iteration) -> {
            assertTrue(pos.getX() >= minX && pos.getX() <= maxX && pos.getY() >= minY && pos.getY() <= maxY && pos.getZ() >= minZ && pos.getZ() <= maxZ,
                () -> pos + " outside " + minX + " " + minY + " " + minZ + " to " + maxX + " " + maxY + " " + maxZ);
            return true;
        });
    }

    // Mostly whole and half block positions, where the floor of a box face is closest to flipping
    private static double coordinate(final Random random) {
        final double base = random.nextInt(200) - 100;
        return switch (random.nextInt(4)) {
            case 0 -> base;
            case 1 -> base + 0.5;
            case 2 -> base + (random.nextDouble() * 2 - 1) * 1.0E-5;
            default -> base + random.nextDouble();
        };
    }

    private static AABB box(final Vec3 pos, final double width, final double height) {
        return new AABB(pos.x - width / 2.0, pos.y, pos.z - width / 2.0, pos.x + width / 2.0, pos.y + height, pos.z + width / 2.0);
    }
}
