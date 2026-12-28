package com.mineinabyss.cartridge.combat;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class FlatArmor {

    public static final float MIN_DAMAGE = 1.0F;

    private FlatArmor() {}

    /**
     * @param damage   what is left of the hit after the i-frame reduction
     * @param lastHurt what the i-frames took off the hit, 0 outside i-frames
     */
    public static float reduce(final float damage, final float lastHurt, final float armor, final float charge) {
        final float minDamage = charged(MIN_DAMAGE, charge);
        if (lastHurt <= 0.0F || !CartridgeGlobalConfig.get().combat.applyArmorOnceDuringIFrames) return reduce(damage, armor, minDamage);
        return reduce(lastHurt + damage, armor, minDamage) - reduce(lastHurt, armor, minDamage);
    }

    /**
     * The damage {@link #reduce} has to be given for the charge to scale what a full hit deals through armor
     */
    public static float beforeArmor(final float fullDamage, final float armor, final float charge) {
        return Math.min(fullDamage, charged(reduce(fullDamage, armor, MIN_DAMAGE), charge) + armor);
    }

    private static float charged(final float damage, final float charge) {
        final float start = Math.min(damage, CartridgeGlobalConfig.get().combat.pvpMinChargeDamage);
        return start + (damage - start) * charge;
    }

    private static float reduce(final float damage, final float armor, final float minDamage) {
        return Math.max(damage - armor, Math.min(damage, minDamage));
    }
}
