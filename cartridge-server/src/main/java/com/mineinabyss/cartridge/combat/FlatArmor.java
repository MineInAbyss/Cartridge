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
    public static float reduce(final float damage, final float lastHurt, final float armor) {
        if (lastHurt <= 0.0F || !CartridgeGlobalConfig.get().combat.applyArmorOnceDuringIFrames) return reduce(damage, armor);
        return reduce(lastHurt + damage, armor) - reduce(lastHurt, armor);
    }

    private static float reduce(final float damage, final float armor) {
        return Math.max(damage - armor, Math.min(damage, MIN_DAMAGE));
    }
}
