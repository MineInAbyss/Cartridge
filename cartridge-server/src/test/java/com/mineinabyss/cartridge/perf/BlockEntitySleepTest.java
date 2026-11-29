package com.mineinabyss.cartridge.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.TagValueInput;
import org.bukkit.support.RegistryHelper;
import org.bukkit.support.environment.AllFeatures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@AllFeatures
class BlockEntitySleepTest {

    @AfterEach
    void reset() throws ReflectiveOperationException {
        BlockEntityTicking.sleepEnabled = false;
        setIgnoreBlockEntityUpdates(false);
    }

    private static void setIgnoreBlockEntityUpdates(final boolean value) throws ReflectiveOperationException {
        final Field field = BlockEntity.class.getDeclaredField("ignoreBlockEntityUpdates");
        field.setAccessible(true);
        field.setBoolean(null, value);
    }

    private static ContainerData dataAccess(final AbstractFurnaceBlockEntity furnace) throws ReflectiveOperationException {
        final Field field = AbstractFurnaceBlockEntity.class.getDeclaredField("dataAccess");
        field.setAccessible(true);
        return (ContainerData) field.get(furnace);
    }

    private static LevelChunk.RebindableTickingBlockEntityWrapper attach(final BlockEntity blockEntity) {
        final LevelChunk.RebindableTickingBlockEntityWrapper wrapper = new LevelChunk.RebindableTickingBlockEntityWrapper(new TickingBlockEntity() {
            @Override
            public void tick() {
            }

            @Override
            public boolean isRemoved() {
                return blockEntity.isRemoved();
            }

            @Override
            public BlockPos getPos() {
                return blockEntity.getBlockPos();
            }

            @Override
            public String getType() {
                return "test";
            }
        });
        wrapper.cartridge$blockEntity = blockEntity;
        blockEntity.cartridge$ticker = wrapper;
        return wrapper;
    }

    private record Hook<T extends BlockEntity>(String name, Consumer<T> setup, Consumer<T> action) {
        Hook(final String name, final Consumer<T> action) {
            this(name, be -> {}, action);
        }
    }

    private static <T extends BlockEntity> void assertHooksWake(final Supplier<T> factory, final List<Hook<T>> hooks) {
        for (final Hook<T> hook : hooks) {
            final T blockEntity = factory.get();
            final LevelChunk.RebindableTickingBlockEntityWrapper wrapper = attach(blockEntity);
            hook.setup().accept(blockEntity);
            wrapper.cartridge$sleeping = true;
            hook.action().accept(blockEntity);
            assertFalse(wrapper.cartridge$sleeping, () -> blockEntity.getClass().getSimpleName() + " " + hook.name() + " must wake");
        }
    }

    private static <T extends BlockEntity> List<Hook<T>> commonHooks() {
        final List<Hook<T>> hooks = new ArrayList<>();
        hooks.add(new Hook<>("loadWithComponents", be -> be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, RegistryHelper.registryAccess(), new CompoundTag()))));
        hooks.add(new Hook<>("loadCustomOnly", be -> be.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, RegistryHelper.registryAccess(), new CompoundTag()))));
        hooks.add(new Hook<>("applyComponents", be -> be.applyComponents(DataComponentMap.EMPTY, DataComponentPatch.EMPTY)));
        hooks.add(new Hook<>("setComponents", be -> be.setComponents(DataComponentMap.EMPTY)));
        hooks.add(new Hook<>("setBlockState", be -> be.setBlockState(be.getBlockState())));
        hooks.add(new Hook<>("setRemoved", BlockEntity::setRemoved));
        hooks.add(new Hook<>("clearRemoved", BlockEntity::clearRemoved));
        hooks.add(new Hook<>("setChanged", BlockEntity::setChanged));
        hooks.add(new Hook<>("setChanged while hoppers ignore updates", be -> {
            try {
                setIgnoreBlockEntityUpdates(true);
                be.setChanged();
                setIgnoreBlockEntityUpdates(false);
            } catch (final ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }));
        return hooks;
    }

    private static <T extends AbstractFurnaceBlockEntity> List<Hook<T>> furnaceHooks() {
        final List<Hook<T>> hooks = commonHooks();
        hooks.add(new Hook<>("setItem input", be -> be.setItem(0, new ItemStack(Items.RAW_IRON))));
        hooks.add(new Hook<>("setItem fuel", be -> be.setItem(1, new ItemStack(Items.COAL))));
        hooks.add(new Hook<>("setItem same input", be -> be.setItem(0, be.getItem(0))));
        hooks.add(new Hook<>("removeItem", be -> be.setItem(1, new ItemStack(Items.COAL, 4)), be -> be.removeItem(1, 1)));
        hooks.add(new Hook<>("removeItemNoUpdate", be -> be.setItem(1, new ItemStack(Items.COAL, 4)), be -> be.removeItemNoUpdate(1)));
        hooks.add(new Hook<>("clearContent", Container::clearContent));
        for (int id = 0; id < 4; id++) {
            final int dataId = id;
            hooks.add(new Hook<>("dataAccess.set " + dataId, be -> {
                try {
                    dataAccess(be).set(dataId, 200);
                } catch (final ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }));
        }
        return hooks;
    }

    @Test
    void furnacesWakeOnEveryHook() {
        assertHooksWake(() -> new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState()), furnaceHooks());
        assertHooksWake(() -> new BlastFurnaceBlockEntity(BlockPos.ZERO, Blocks.BLAST_FURNACE.defaultBlockState()), furnaceHooks());
        assertHooksWake(() -> new SmokerBlockEntity(BlockPos.ZERO, Blocks.SMOKER.defaultBlockState()), furnaceHooks());
    }

    @Test
    void campfireWakesOnEveryHook() {
        final List<Hook<CampfireBlockEntity>> hooks = commonHooks();
        hooks.add(new Hook<>("placeFood", be -> assertThrows(NullPointerException.class, () -> be.placeFood(null, null, new ItemStack(Items.BEEF)), "placeFood needs a level after its wake")));
        assertHooksWake(() -> new CampfireBlockEntity(BlockPos.ZERO, Blocks.CAMPFIRE.defaultBlockState()), hooks);
    }

    @Test
    void beehiveWakesOnEveryHook() {
        final List<Hook<BeehiveBlockEntity>> hooks = commonHooks();
        hooks.add(new Hook<>("storeBee", be -> be.storeBee(BeehiveBlockEntity.Occupant.create(0))));
        assertHooksWake(() -> new BeehiveBlockEntity(BlockPos.ZERO, Blocks.BEEHIVE.defaultBlockState()), hooks);
    }

    @Test
    void furnacePredicate() {
        final FurnaceBlockEntity furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        final ItemStack[] slotValues = {ItemStack.EMPTY, new ItemStack(Items.RAW_IRON), new ItemStack(Items.COAL), new ItemStack(Items.COAL, 0)};
        for (final int lit : new int[] {-1, 0, 1, 200}) {
            for (final int cooking : new int[] {-1, 0, 1, 50}) {
                for (final ItemStack input : slotValues) {
                    for (final ItemStack fuel : slotValues) {
                        furnace.litTimeRemaining = lit;
                        furnace.cookingTimer = cooking;
                        furnace.setItem(0, input.copy());
                        furnace.setItem(1, fuel.copy());
                        final boolean expected = lit <= 0 && cooking <= 0 && (input.isEmpty() || fuel.isEmpty());
                        assertEquals(expected, furnace.cartridge$idle(), () -> lit + " " + cooking + " " + input + " " + fuel);
                    }
                }
            }
        }
        furnace.litTimeRemaining = 0;
        furnace.cookingTimer = 0;
        furnace.setItem(0, ItemStack.EMPTY);
        furnace.setItem(1, ItemStack.EMPTY);
        furnace.setItem(2, new ItemStack(Items.IRON_INGOT));
        assertTrue(furnace.cartridge$idle(), "the output slot does not keep a furnace awake");
    }

    @Test
    void campfirePredicate() {
        final CampfireBlockEntity campfire = new CampfireBlockEntity(BlockPos.ZERO, Blocks.CAMPFIRE.defaultBlockState());
        assertTrue(campfire.cartridge$idle());
        for (int slot = 0; slot < 4; slot++) {
            campfire.cookingProgress[slot] = 1;
            assertFalse(campfire.cartridge$idle());
            campfire.cookingProgress[slot] = 0;
            campfire.getItems().set(slot, new ItemStack(Items.BEEF));
            assertFalse(campfire.cartridge$idle());
            campfire.getItems().set(slot, ItemStack.EMPTY);
            assertTrue(campfire.cartridge$idle());
        }
    }

    @Test
    void beehivePredicate() {
        final BeehiveBlockEntity hive = new BeehiveBlockEntity(BlockPos.ZERO, Blocks.BEEHIVE.defaultBlockState());
        assertTrue(hive.cartridge$idle());
        hive.storeBee(BeehiveBlockEntity.Occupant.create(0));
        assertFalse(hive.cartridge$idle());
    }

    @Test
    void sleepNeedsToggleOwnWrapperAndIdle() {
        final FurnaceBlockEntity furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        final LevelChunk.RebindableTickingBlockEntityWrapper wrapper = attach(furnace);

        furnace.cartridge$sleepIfIdle();
        assertFalse(wrapper.cartridge$sleeping, "toggle off");

        BlockEntityTicking.sleepEnabled = true;
        furnace.cartridge$sleepIfIdle();
        assertTrue(wrapper.cartridge$sleeping);

        wrapper.cartridge$sleeping = false;
        furnace.litTimeRemaining = 10;
        furnace.cartridge$sleepIfIdle();
        assertFalse(wrapper.cartridge$sleeping, "lit");
        furnace.litTimeRemaining = 0;

        final FurnaceBlockEntity other = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        wrapper.cartridge$blockEntity = other;
        furnace.cartridge$sleepIfIdle();
        assertFalse(wrapper.cartridge$sleeping, "wrapper bound to another block entity");
        wrapper.cartridge$blockEntity = furnace;

        furnace.setRemoved();
        furnace.cartridge$sleepIfIdle();
        assertFalse(wrapper.cartridge$sleeping, "removed");
    }

    @Test
    void sleeperCheckWakesWhenNotIdle() {
        BlockEntityTicking.sleepEnabled = true;
        final FurnaceBlockEntity furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        final LevelChunk.RebindableTickingBlockEntityWrapper wrapper = attach(furnace);
        furnace.cartridge$sleepIfIdle();
        assertFalse(BlockEntityTicking.checkSleeper(wrapper));
        assertTrue(wrapper.cartridge$sleeping);
        furnace.litTimeRemaining = 5;
        assertTrue(BlockEntityTicking.checkSleeper(wrapper));
        assertFalse(wrapper.cartridge$sleeping);
    }
}
