package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class ActivationGridTest {
    private static AABB box(final Random random, final double spread, final double width, final double height) {
        final double x = (random.nextDouble() - 0.5) * spread;
        final double y = random.nextDouble() * 384 - 64;
        final double z = (random.nextDouble() - 0.5) * spread;
        return new AABB(x - width / 2, y, z - width / 2, x + width / 2, y + height, z + width / 2);
    }

    @Test
    void matchesPaperBoxIntersection() {
        final Random random = new Random(42);
        final ActivationGrid grid = new ActivationGrid();
        final int[] ranges = {0, 1, 16, 32, 48};
        for (int round = 0; round < 50; round++) {
            final int maxRange = 48;
            final double vertical = round % 2 == 0 ? 384 : 20;
            final List<AABB> players = new ArrayList<>();
            final int playerCount = random.nextInt(40);
            for (int i = 0; i < playerCount; i++) {
                players.add(box(random, 600, 0.6 + random.nextDouble() * 2, 1.8));
            }
            grid.build(players, maxRange, vertical);
            for (int i = 0; i < 2000; i++) {
                final AABB entity = box(random, 700, random.nextDouble() * 4, random.nextDouble() * 3);
                final int range = ranges[random.nextInt(ranges.length)];
                boolean expected = false;
                for (final AABB player : players) {
                    if (player.inflate(range, vertical, range).intersects(entity)) {
                        expected = true;
                        break;
                    }
                }
                assertEquals(expected, grid.anyInRange(entity, range), () -> "entity " + entity + " range " + range);
            }
        }
    }
}
