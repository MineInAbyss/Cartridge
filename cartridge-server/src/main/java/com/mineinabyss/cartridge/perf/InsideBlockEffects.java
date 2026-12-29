package com.mineinabyss.cartridge.perf;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.advancements.triggers.EnterBlockTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.WaterFluid;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.NullMarked;

/**
 * Decides which blocks and entities can make an inside block check do anything, so the check can skip chunk sections that hold none of those blocks
 */
@NullMarked
public final class InsideBlockEffects {
    private static final ClassValue<Boolean> BLOCK_HAS_ENTITY_INSIDE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return declaresUpTo(type, BlockBehaviour.class, "entityInside",
                BlockState.class, Level.class, BlockPos.class, Entity.class, InsideBlockEffectApplier.class, boolean.class);
        }
    };

    private static final ClassValue<Boolean> ENTITY_HAS_ON_INSIDE_BLOCK = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return declaresUpTo(type, Entity.class, "onInsideBlock", BlockState.class);
        }
    };

    static final ClassValue<Boolean> ENTITY_HAS_COLLIDED_WITH_FLUID = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return declaresUpTo(type, Entity.class, "collidedWithFluid", FluidState.class, BlockPos.class, Vec3.class, Vec3.class);
        }
    };

    // Water's only inside effect is EXTINGUISH, which goes through these, so an override could see a skipped water cell
    static final ClassValue<Boolean> ENTITY_HAS_FIRE_HOOKS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return declaresUpTo(type, Entity.class, "clearFire")
                || declaresUpTo(type, Entity.class, "setRemainingFireTicks", int.class)
                || declaresUpTo(type, Entity.class, "getRemainingFireTicks");
        }
    };

    public static final int KIND_NONE = 0;
    public static final int KIND_STRICT = 1;
    public static final int KIND_WATER = 2;
    public static final int KIND_TRIPWIRE = 3;

    public static final int SKIP_WATER = 1;
    public static final int SKIP_TRIPWIRE = 2;

    private InsideBlockEffects() {
    }

    /**
     * Which cell set of a chunk section counts this state, every state with a fluid or an inside effect is in exactly one of strict, water and tripwire
     */
    public static int kindOf(final BlockState state) {
        final FluidState fluid = state.getFluidState();
        final boolean hasInsideEffect = state.cartridge$hasInsideEffect();
        if (!hasInsideEffect && fluid.isEmpty()) {
            return KIND_NONE;
        }
        // Exact classes, so a subclass with its own entityInside or a datapack water tag cannot change the result
        if (state.getBlock().getClass() == TripWireBlock.class && fluid.isEmpty()) {
            return KIND_TRIPWIRE;
        }
        if (!hasInsideEffect && fluid.getType() instanceof WaterFluid) {
            return KIND_WATER;
        }
        return KIND_STRICT;
    }

    public static boolean waterCellsSkippable(final Entity entity) {
        return entity.getRemainingFireTicks() <= 0 && !overridesWaterHooks(entity.getClass());
    }

    static boolean overridesWaterHooks(final Class<?> type) {
        return ENTITY_HAS_COLLIDED_WITH_FLUID.get(type) || ENTITY_HAS_FIRE_HOOKS.get(type);
    }

    /**
     * {@link #SKIP_WATER} and {@link #SKIP_TRIPWIRE} flags for a non player entity, read once per inside block check.
     * Water only clears fire ticks, which changes nothing while they are 0 or below, and tripwire returns before its event when no state fires one
     */
    public static int skippableKinds(final Entity entity) {
        int kinds = waterCellsSkippable(entity) ? SKIP_WATER : 0;
        final io.papermc.paper.configuration.GlobalConfiguration.BlockUpdates blockUpdates = io.papermc.paper.configuration.GlobalConfiguration.get().blockUpdates;
        if (blockUpdates.disableTripwireUpdates && blockUpdates.cartridge$noTripwireInsideEventStates()) {
            kinds |= SKIP_TRIPWIRE;
        }
        return kinds;
    }

    public static long insideMask(final LevelChunkSection section, final int skippableKinds) {
        long mask = section.cartridge$strictCellMask();
        if ((skippableKinds & SKIP_WATER) == 0) {
            mask |= section.cartridge$waterCellMask();
        }
        if ((skippableKinds & SKIP_TRIPWIRE) == 0) {
            mask |= section.cartridge$tripwireCellMask();
        }
        return mask;
    }

    // State flags never change, so a block's answer holds for the whole run
    private static final Map<Block, Boolean> ALWAYS_COUNTED = new ConcurrentHashMap<>();

    /**
     * Portal blocks are counted too, so the vanilla enter_end_gateway criterion every new player has stays covered
     */
    public static boolean hasEntityInside(final Block block) {
        return block instanceof Portal || BLOCK_HAS_ENTITY_INSIDE.get(block.getClass());
    }

    /**
     * Whether skipping every block without an inside effect or fluid leaves this entity's onInsideBlock calls unchanged.
     * A player passes only when each of their enter_block criteria names blocks whose every state has an inside effect or a fluid, since those sections are never skipped
     */
    public static boolean onInsideBlockSkippable(final Entity entity) {
        if (entity instanceof ServerPlayer player) {
            final PlayerAdvancements advancements = player.getAdvancements();
            final int version = advancements.cartridge$listenerVersion();
            if (advancements.cartridge$enterBlockCheckedVersion != version) {
                advancements.cartridge$enterBlockCovered = enterBlockCriteriaCovered(advancements);
                advancements.cartridge$enterBlockCheckedVersion = version;
            }
            return advancements.cartridge$enterBlockCovered;
        }
        return !ENTITY_HAS_ON_INSIDE_BLOCK.get(entity.getClass());
    }

    private static boolean enterBlockCriteriaCovered(final PlayerAdvancements advancements) {
        final Map<PlayerAdvancements.TriggerInstanceKey, EnterBlockTrigger.TriggerInstance> listeners = advancements.getTriggerMapForType(CriteriaTriggers.ENTER_BLOCK);
        if (listeners == null || listeners.isEmpty()) {
            return true;
        }
        for (final EnterBlockTrigger.TriggerInstance instance : listeners.values()) {
            final Optional<HolderSet<Block>> blocks = instance.block();
            if (blocks.isEmpty()) {
                return false;
            }
            for (final Holder<Block> block : blocks.get()) {
                if (!ALWAYS_COUNTED.computeIfAbsent(block.value(), InsideBlockEffects::alwaysCounted)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean alwaysCounted(final Block block) {
        for (final BlockState state : block.getStateDefinition().getPossibleStates()) {
            if (!state.cartridge$hasInsideEffect() && state.getFluidState().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    public static boolean declaresUpTo(Class<?> type, final Class<?> base, final String name, final Class<?>... parameters) {
        while (type != null && type != base) {
            try {
                type.getDeclaredMethod(name, parameters);
                return true;
            } catch (final NoSuchMethodException ignored) {
                type = type.getSuperclass();
            }
        }
        return false;
    }
}
