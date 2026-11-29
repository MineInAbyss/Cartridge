package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.configuration.type.DespawnRange;
import io.papermc.paper.configuration.type.number.IntOr;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;

class DespawnPlayersTest {
    private static DespawnRange range(final int horizontal, final int vertical) throws Exception {
        final DespawnRange range = horizontal == vertical
            ? new DespawnRange(new IntOr.Default(OptionalInt.of(horizontal)))
            : new DespawnRange(new IntOr.Default(OptionalInt.of(horizontal)), new IntOr.Default(OptionalInt.of(vertical)), true);
        range.preComputed(128, "test");
        return range;
    }

    private static final class Mob {
        double x, y, z;
        final DespawnPlayers.Cache cache = new DespawnPlayers.Cache();
    }

    private static boolean outside(final DespawnRange range, final DespawnRange.Shape shape, final double[] player, final Mob mob) {
        final double dy = Math.abs(player[1] - mob.y);
        return range.shouldDespawn(shape, square(player[0] - mob.x), dy * dy, square(player[2] - mob.z), dy);
    }

    private static double square(final double value) {
        return value * value;
    }

    @Test
    void skippedLookupsAgreeWithTheNearestPlayer() throws Exception {
        final DespawnRange[][] pairs = {
            {range(32, 32), range(128, 128)},
            {range(48, 24), range(128, 64)},
            {range(20, 40), range(90, 120)},
        };
        final Random random = new Random(7);
        int skippedInside = 0;
        int skippedBetween = 0;
        for (final DespawnRange[] pair : pairs) {
            for (final DespawnRange.Shape shape : DespawnRange.Shape.values()) {
                final DespawnRange soft = pair[0];
                final DespawnRange hard = pair[1];
                final DespawnPlayers despawnPlayers = new DespawnPlayers();
                final List<DespawnPlayers.Tracked> ids = new ArrayList<>();
                final List<double[]> players = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    ids.add(new DespawnPlayers.Tracked());
                    players.add(new double[]{random.nextDouble() * 400, random.nextDouble() * 200, random.nextDouble() * 400});
                }
                final List<Mob> mobs = new ArrayList<>();
                for (int i = 0; i < 300; i++) {
                    final Mob mob = new Mob();
                    mob.x = random.nextDouble() * 500 - 50;
                    mob.y = random.nextDouble() * 220 - 10;
                    mob.z = random.nextDouble() * 500 - 50;
                    mobs.add(mob);
                }
                for (int step = 0; step < 300; step++) {
                    for (final double[] player : players) {
                        final double speed = random.nextInt(50) == 0 ? 60 : 0.6;
                        player[0] += (random.nextDouble() - 0.5) * speed;
                        player[1] += (random.nextDouble() - 0.5) * speed;
                        player[2] += (random.nextDouble() - 0.5) * speed;
                    }
                    if (random.nextInt(40) == 0) {
                        ids.add(new DespawnPlayers.Tracked());
                        players.add(new double[]{random.nextDouble() * 400, random.nextDouble() * 200, random.nextDouble() * 400});
                    }
                    if (players.size() > 1 && random.nextInt(40) == 0) {
                        final int removed = random.nextInt(players.size());
                        ids.remove(removed);
                        players.remove(removed);
                    }
                    final int count = players.size();
                    final double[] x = new double[count];
                    final double[] y = new double[count];
                    final double[] z = new double[count];
                    for (int i = 0; i < count; i++) {
                        x[i] = players.get(i)[0];
                        y[i] = players.get(i)[1];
                        z[i] = players.get(i)[2];
                    }
                    despawnPlayers.track(count, ids::get, x, y, z);

                    for (final Mob mob : mobs) {
                        final double mobSpeed = random.nextInt(100) == 0 ? 30 : 0.4;
                        mob.x += (random.nextDouble() - 0.5) * mobSpeed;
                        mob.y += (random.nextDouble() - 0.5) * mobSpeed;
                        mob.z += (random.nextDouble() - 0.5) * mobSpeed;

                        int nearestIndex = -1;
                        double[] nearest = null;
                        double nearestDistance = Double.POSITIVE_INFINITY;
                        for (final double[] player : players) {
                            final double distance = Math.sqrt(square(player[0] - mob.x) + square(player[1] - mob.y) + square(player[2] - mob.z));
                            if (distance < nearestDistance) {
                                nearestDistance = distance;
                                nearest = player;
                                nearestIndex = players.indexOf(player);
                            }
                        }

                        final int state = despawnPlayers.classify(mob.cache, mob.x, mob.y, mob.z,
                            soft.cartridge$innerRadius(shape), soft.cartridge$outerRadius(shape), hard.cartridge$innerRadius(shape));
                        if (state == DespawnPlayers.INSIDE_SOFT) {
                            skippedInside++;
                            assertEquals(false, outside(soft, shape, nearest, mob));
                            assertEquals(false, outside(hard, shape, nearest, mob));
                        } else if (state == DespawnPlayers.BETWEEN_SOFT_AND_HARD) {
                            skippedBetween++;
                            assertEquals(true, outside(soft, shape, nearest, mob));
                            assertEquals(false, outside(hard, shape, nearest, mob));
                        } else {
                            despawnPlayers.remember(mob.cache, ids.get(nearestIndex), nearest[0], nearest[1], nearest[2], mob.x, mob.y, mob.z);
                        }
                    }
                }
            }
        }
        assertTrue(skippedInside > 5_000, "inside skips " + skippedInside);
        assertTrue(skippedBetween > 5_000, "between skips " + skippedBetween);
    }

    @Test
    void radiiBoundTheShape() throws Exception {
        final Random random = new Random(3);
        for (final DespawnRange range : new DespawnRange[]{range(32, 32), range(48, 24), range(20, 40)}) {
            for (final DespawnRange.Shape shape : DespawnRange.Shape.values()) {
                final double inner = range.cartridge$innerRadius(shape);
                final double outer = range.cartridge$outerRadius(shape);
                for (int i = 0; i < 100_000; i++) {
                    final double dx = (random.nextDouble() - 0.5) * 2 * outer * 1.2;
                    final double dy = (random.nextDouble() - 0.5) * 2 * outer * 1.2;
                    final double dz = (random.nextDouble() - 0.5) * 2 * outer * 1.2;
                    final double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    final boolean despawn = range.shouldDespawn(shape, dx * dx, dy * dy, dz * dz, Math.abs(dy));
                    if (distance < inner) assertEquals(false, despawn);
                    if (distance > outer) assertEquals(true, despawn);
                }
            }
        }
    }
}
