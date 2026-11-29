package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.Random;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.material.WaterFluid;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.Test;

@AllFeatures
class SectionCellsTest {
    private static long bruteRange(final int minX, final int minY, final int minZ, final int maxX, final int maxY, final int maxZ) {
        long mask = 0L;
        for (int y = Math.max(minY, 0); y <= Math.min(maxY, 15); y++) {
            for (int z = Math.max(minZ, 0); z <= Math.min(maxZ, 15); z++) {
                for (int x = Math.max(minX, 0); x <= Math.min(maxX, 15); x++) {
                    mask |= 1L << SectionCells.cellOf(x, y, z);
                }
            }
        }
        return mask;
    }

    @Test
    void rangeMaskMatchesBruteForce() {
        final Random random = new Random(7);
        for (int i = 0; i < 20000; i++) {
            final int minX = random.nextInt(24) - 4, minY = random.nextInt(24) - 4, minZ = random.nextInt(24) - 4;
            final int maxX = minX + random.nextInt(10) - 2, maxY = minY + random.nextInt(10) - 2, maxZ = minZ + random.nextInt(10) - 2;
            assertEquals(bruteRange(minX, minY, minZ, maxX, maxY, maxZ), SectionCells.rangeMask(minX, minY, minZ, maxX, maxY, maxZ));
        }
    }

    @Test
    void packedPositionMatchesCoordinates() {
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    assertEquals(SectionCells.cellOf(x, y, z), SectionCells.cellOfPacked(x | (z << 4) | (y << 8)));
                }
            }
        }
    }

    private static long[] bruteMasks(final LevelChunkSection section) {
        long fluid = 0L, effect = 0L;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    final BlockState state = section.getBlockState(x, y, z);
                    final long bit = 1L << SectionCells.cellOf(x, y, z);
                    if (!state.getFluidState().isEmpty()) {
                        fluid |= bit;
                        effect |= bit;
                    }
                    if (state.cartridge$hasInsideEffect()) {
                        effect |= bit;
                    }
                }
            }
        }
        return new long[] {fluid, effect};
    }

    private static void assertMasks(final LevelChunkSection section) {
        final long[] expected = bruteMasks(section);
        assertEquals(expected[0], section.cartridge$fluidCellMask(), "fluid cells");
        assertEquals(expected[1], section.cartridge$effectCellMask(), "effect cells");
    }

    @Test
    void sectionMasksFollowEveryChange() {
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        final BlockState[] palette = {
            Blocks.AIR.defaultBlockState(),
            Blocks.STONE.defaultBlockState(),
            Blocks.WATER.defaultBlockState(),
            Blocks.LAVA.defaultBlockState(),
            Blocks.COBWEB.defaultBlockState(),
            Blocks.KELP.defaultBlockState(),
            Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
            Blocks.OAK_LEAVES.defaultBlockState(),
            Blocks.POWDER_SNOW.defaultBlockState(),
        };
        final Random random = new Random(11);
        final LevelChunkSection section = new LevelChunkSection(factory);
        assertMasks(section);
        for (int round = 0; round < 40; round++) {
            // Small clusters leave most cells empty, so cleared cells are checked as well as filled ones
            final int changes = 1 + random.nextInt(200);
            for (int i = 0; i < changes; i++) {
                final BlockState state = palette[random.nextInt(palette.length)];
                section.setBlockState(random.nextInt(8), random.nextInt(16), random.nextInt(8), state, false);
            }
            assertMasks(section);
            assertMasks(section.copy());

            final LevelChunkSection recounted = section.copy();
            recounted.recalcBlockCounts();
            assertMasks(recounted);
        }

        final LevelChunkSection filled = new LevelChunkSection(factory);
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    filled.setBlockState(x, y, z, Blocks.WATER.defaultBlockState(), false);
                }
            }
        }
        filled.recalcBlockCounts();
        assertEquals(-1L, filled.cartridge$fluidCellMask());
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    filled.setBlockState(x, y, z, Blocks.STONE.defaultBlockState(), false);
                }
            }
        }
        assertMasks(filled);
    }

    private static void assertKindMasks(final LevelChunkSection section) {
        long strict = 0L, water = 0L, tripwire = 0L;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    final BlockState state = section.getBlockState(x, y, z);
                    final long bit = 1L << SectionCells.cellOf(x, y, z);
                    if (state.getBlock() == Blocks.TRIPWIRE) {
                        tripwire |= bit;
                    } else if (!state.cartridge$hasInsideEffect() && state.getFluidState().getType() instanceof WaterFluid) {
                        water |= bit;
                    } else if (state.cartridge$hasInsideEffect() || !state.getFluidState().isEmpty()) {
                        strict |= bit;
                    }
                }
            }
        }
        assertEquals(strict, section.cartridge$strictCellMask(), "strict cells");
        assertEquals(water, section.cartridge$waterCellMask(), "water cells");
        assertEquals(tripwire, section.cartridge$tripwireCellMask(), "tripwire cells");
        assertEquals(section.cartridge$effectCellMask(), strict | water | tripwire, "effect cells are the union");
    }

    @Test
    void kindMasksFollowEveryChange() {
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        final BlockState[] palette = {
            Blocks.AIR.defaultBlockState(),
            Blocks.STONE.defaultBlockState(),
            Blocks.WATER.defaultBlockState(),
            Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 3),
            Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 7),
            Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 8),
            Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
            Blocks.KELP.defaultBlockState(),
            Blocks.LAVA.defaultBlockState(),
            Blocks.BUBBLE_COLUMN.defaultBlockState(),
            Blocks.COBWEB.defaultBlockState(),
            Blocks.TRIPWIRE.defaultBlockState(),
            Blocks.TRIPWIRE.defaultBlockState().setValue(BlockStateProperties.ATTACHED, true).setValue(BlockStateProperties.NORTH, true),
            Blocks.TRIPWIRE.defaultBlockState().setValue(BlockStateProperties.DISARMED, true).setValue(BlockStateProperties.POWERED, true),
        };
        final Random random = new Random(17);
        final LevelChunkSection section = new LevelChunkSection(factory);
        assertKindMasks(section);
        for (int round = 0; round < 40; round++) {
            final int changes = 1 + random.nextInt(200);
            for (int i = 0; i < changes; i++) {
                final BlockState state = palette[random.nextInt(palette.length)];
                section.setBlockState(random.nextInt(8), random.nextInt(16), random.nextInt(8), state, false);
                assertKindMasks(section);
            }
            assertKindMasks(section.copy());

            final LevelChunkSection recounted = section.copy();
            recounted.recalcBlockCounts();
            assertKindMasks(recounted);
        }
    }

    @Test
    void fluidStampChangesWhenFluidCellsCan() {
        final PalettedContainerFactory factory = PalettedContainerFactory.create(RegistryHelper.registryAccess());
        final BlockState[] dry = {
            Blocks.AIR.defaultBlockState(),
            Blocks.STONE.defaultBlockState(),
            Blocks.COBWEB.defaultBlockState(),
            Blocks.OAK_LEAVES.defaultBlockState(),
        };
        final BlockState[] wet = {
            Blocks.WATER.defaultBlockState(),
            Blocks.LAVA.defaultBlockState(),
            Blocks.KELP.defaultBlockState(),
            Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
        };
        final Random random = new Random(13);
        final LevelChunkSection section = new LevelChunkSection(factory);
        for (int i = 0; i < 20000; i++) {
            final int x = random.nextInt(16), y = random.nextInt(16), z = random.nextInt(16);
            final BlockState previous = section.getBlockState(x, y, z);
            final BlockState state = random.nextBoolean() ? dry[random.nextInt(dry.length)] : wet[random.nextInt(wet.length)];
            final long cellsBefore = section.cartridge$fluidCellMask();
            final int stampBefore = section.cartridge$fluidStamp;
            section.setBlockState(x, y, z, state, false);
            final boolean touchesFluid = previous != state && (!previous.getFluidState().isEmpty() || !state.getFluidState().isEmpty());
            if (touchesFluid) {
                assertNotEquals(stampBefore, section.cartridge$fluidStamp, "stamp after a fluid change");
            } else {
                assertEquals(stampBefore, section.cartridge$fluidStamp, "stamp after a dry change");
                assertEquals(cellsBefore, section.cartridge$fluidCellMask(), "fluid cells after a dry change");
            }
        }

        final int stampBefore = section.cartridge$fluidStamp;
        section.recalcBlockCounts();
        assertNotEquals(stampBefore, section.cartridge$fluidStamp, "stamp after a recount");
    }
}
