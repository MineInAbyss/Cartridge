package net.minecraft.world.level.block.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.spigotmc.SpigotWorldConfig;

@AllFeatures
class HopperLookupCacheTest {
    private final Map<Long, LevelChunkSection> sections = new HashMap<>();
    private final Map<BlockPos, BlockEntity> blockEntities = new HashMap<>();
    private int stateReads;
    private Level level;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        this.level = mock(Level.class);
        final Field spigotConfig = Level.class.getField("spigotConfig");
        spigotConfig.setAccessible(true);
        spigotConfig.set(this.level, mock(SpigotWorldConfig.class));
        when(this.level.hasChunkAt(any(BlockPos.class))).thenReturn(true);
        when(this.level.getChunkIfLoaded(anyInt(), anyInt())).thenAnswer(call -> this.chunk(call.getArgument(0), call.getArgument(1)));
        when(this.level.getBlockState(any(BlockPos.class))).thenAnswer(call -> {
            this.stateReads++;
            final BlockPos pos = call.getArgument(0);
            return this.section(pos).getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        });
        when(this.level.getBlockStateIfLoaded(any(BlockPos.class))).thenAnswer(call -> {
            final BlockPos pos = call.getArgument(0);
            return this.section(pos).getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        });
        when(this.level.getBlockEntity(any(BlockPos.class))).thenAnswer(call -> this.blockEntities.get(call.<BlockPos>getArgument(0)));
    }

    private LevelChunkSection section(final BlockPos pos) {
        return this.sections.computeIfAbsent(((long) (pos.getX() >> 4) << 32) | ((pos.getZ() >> 4) & 0xFFFFFFFFL), _ -> new LevelChunkSection(PalettedContainerFactory.create(RegistryHelper.registryAccess())));
    }

    private LevelChunk chunk(final int x, final int z) {
        final LevelChunk chunk = mock(LevelChunk.class);
        final LevelChunkSection section = this.section(new BlockPos(x << 4, 0, z << 4));
        when(chunk.getSections()).thenReturn(new LevelChunkSection[]{section});
        when(chunk.getSectionIndex(anyInt())).thenAnswer(call -> call.<Integer>getArgument(0) >> 4);
        return chunk;
    }

    private void place(final BlockPos pos, final BlockState state) {
        this.section(pos).setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
        final BlockEntity old = this.blockEntities.remove(pos);
        if (old != null) old.setRemoved();
        if (state.is(Blocks.CHEST)) this.blockEntities.put(pos, new ChestBlockEntity(pos, state));
        if (state.is(Blocks.BARREL)) this.blockEntities.put(pos, new BarrelBlockEntity(pos, state));
    }

    private Container lookup(final HopperBlockEntity.CartridgeLookup lookup, final BlockPos pos) {
        return lookup.container(this.level, pos, lookup.state(this.level, pos));
    }

    @Test
    void reusesStateAndContainerWhileSectionIsUnchanged() {
        final BlockPos pos = new BlockPos(1, 1, 1);
        this.place(pos, Blocks.BARREL.defaultBlockState());
        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        final Container first = this.lookup(lookup, pos);
        final int reads = this.stateReads;
        assertSame(this.blockEntities.get(pos), first);
        assertSame(first, this.lookup(lookup, pos));
        assertEquals(reads, this.stateReads);
    }

    @Test
    void blockChangeAndRemovedBlockEntityAreSeen() {
        final BlockPos pos = new BlockPos(1, 1, 1);
        this.place(pos, Blocks.BARREL.defaultBlockState());
        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        this.lookup(lookup, pos);

        this.place(pos, Blocks.STONE.defaultBlockState());
        assertNull(this.lookup(lookup, pos));

        this.place(pos, Blocks.BARREL.defaultBlockState());
        final BlockEntity barrel = this.blockEntities.get(pos);
        assertSame(barrel, this.lookup(lookup, pos));

        barrel.setRemoved();
        final BarrelBlockEntity replacement = new BarrelBlockEntity(pos, barrel.getBlockState());
        this.blockEntities.put(pos, replacement);
        assertSame(replacement, this.lookup(lookup, pos));
    }

    @Test
    void emptyPositionIsCachedUntilAContainerIsPlaced() {
        final BlockPos pos = new BlockPos(2, 3, 4);
        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        assertNull(this.lookup(lookup, pos));
        assertNull(this.lookup(lookup, pos));
        this.place(pos, Blocks.CHEST.defaultBlockState());
        assertSame(this.blockEntities.get(pos), this.lookup(lookup, pos));
    }

    @Test
    void composterIsLookedUpEveryTime() {
        final BlockPos pos = new BlockPos(1, 1, 1);
        this.place(pos, Blocks.COMPOSTER.defaultBlockState());
        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        assertNotSame(this.lookup(lookup, pos), this.lookup(lookup, pos));
    }

    @Test
    void doubleChestAcrossChunksWatchesTheOtherHalf() {
        final BlockState left = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT);
        final BlockPos pos = new BlockPos(15, 1, 1);
        final BlockPos otherPos = pos.relative(ChestBlock.getConnectedDirection(left));
        assertTrue(otherPos.getX() >> 4 != pos.getX() >> 4, "the halves must sit in different chunks");
        final BlockState right = left.setValue(ChestBlock.TYPE, ChestType.RIGHT);
        this.place(pos, left);
        this.place(otherPos, right);

        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        final CompoundContainer compound = assertInstanceOf(CompoundContainer.class, this.lookup(lookup, pos));
        assertTrue(compound.contains((Container) this.blockEntities.get(otherPos)));
        assertSame(compound, this.lookup(lookup, pos));

        this.place(otherPos, Blocks.STONE.defaultBlockState());
        final Container single = this.lookup(lookup, pos);
        assertSame(this.blockEntities.get(pos), single);
    }

    @Test
    void chestPointingAtAMissingHalfIsNotCached() {
        final BlockState left = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT);
        final BlockPos pos = new BlockPos(15, 1, 5);
        this.place(pos, left);
        final HopperBlockEntity.CartridgeLookup lookup = new HopperBlockEntity.CartridgeLookup();
        assertSame(this.blockEntities.get(pos), this.lookup(lookup, pos));

        final BlockPos otherPos = pos.relative(ChestBlock.getConnectedDirection(left));
        assertTrue(otherPos.getX() >> 4 != pos.getX() >> 4, "the halves must sit in different chunks");
        this.place(otherPos, left.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        assertInstanceOf(CompoundContainer.class, this.lookup(lookup, pos));
    }
}
