package com.mineinabyss.cartridge.region;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class WaterFreeze {

    // Freeze time of the water that last froze the player, 0 once defrosted
    private int time;
    // Equal to time while completely frozen in water, counts down after leaving it
    private int thawTicks;

    /**
     * True when the freeze ticks were already updated, vanilla must then not thaw the entity this tick
     */
    public static boolean tick(final LivingEntity entity) {
        return entity instanceof ServerPlayer player && player.waterFreeze.tick(player);
    }

    public static boolean isDefrosting(final LivingEntity entity) {
        return entity instanceof ServerPlayer player && player.waterFreeze.isDefrosting();
    }

    private boolean tick(final ServerPlayer player) {
        final int waterTime = waterTime(player);
        final int frozen = player.getTicksFrozen();
        if (waterTime == 0 && (this.time == 0 || frozen <= 0 || player.freezeLocked || player.isInPowderSnow)) {
            this.time = 0;
            this.thawTicks = 0;
            return false;
        }

        final int required = player.getTicksRequiredToFreeze();
        player.setTicksFrozen(waterTime > 0 ? this.freeze(frozen, required, player.tickCount, waterTime) : this.defrost(frozen, required, player.tickCount));
        return true;
    }

    private static int waterTime(final ServerPlayer player) {
        if (!player.isInWater() || player.freezeLocked || !player.canFreeze()) return 0;
        final Integer time = CartridgeRegions.instance().setting(player, RegionSetting.WATER_FREEZE_TIME);
        return time == null ? 0 : time;
    }

    boolean isDefrosting() {
        return this.thawTicks > 0 && this.thawTicks < this.time;
    }

    int freeze(final int frozen, final int required, final int tick, final int waterTime) {
        final int result = Math.min(required, frozen + change(tick, required, waterTime));
        this.time = waterTime;
        this.thawTicks = result == required ? waterTime : 0;
        return result;
    }

    /**
     * Clients only show frozen hearts and shaking from required and up, so a completely frozen player stays there until the time is up
     */
    int defrost(final int frozen, final int required, final int tick) {
        if (frozen >= required && this.thawTicks > 0) return --this.thawTicks == 0 ? 0 : frozen;
        this.thawTicks = 0;
        return Math.max(0, frozen - change(tick, required, this.time));
    }

    /**
     * Whole freeze ticks to add or remove this tick, any run of time consecutive ticks adds up to exactly required
     */
    private static int change(final int tick, final int required, final int time) {
        return (int) ((long) tick * required / time - (tick - 1L) * required / time);
    }
}
