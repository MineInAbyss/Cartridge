package com.mineinabyss.cartridge.perf;

import java.util.Collection;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.NullMarked;

/**
 * Entity classes that can pass {@code Entity.isPushable()}, which is false unless a class below Entity overrides it or {@code isCollidable(boolean)}
 */
@NullMarked
public final class PushCandidates {
    private static volatile Set<String> neverPushable = Set.of();
    private static volatile boolean configured;

    private static final ClassValue<Boolean> MAY_BE_PUSHABLE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return mayBePushable(type, neverPushable);
        }
    };

    private PushCandidates() {
    }

    /**
     * Only the first call counts, since answers are kept per class for the whole run and chunks keep their candidate lists from them
     */
    public static void configureOnce(final Collection<String> neverPushableClasses) {
        if (configured) {
            return;
        }
        neverPushable = Set.copyOf(neverPushableClasses);
        configured = true;
    }

    public static boolean mayBePushable(final Class<? extends Entity> type) {
        return MAY_BE_PUSHABLE.get(type);
    }

    static boolean mayBePushable(final Class<?> type, final Set<String> neverPushableClasses) {
        if (neverPushableClasses.contains(type.getName())) {
            return false;
        }
        return InsideBlockEffects.declaresUpTo(type, Entity.class, "isPushable")
            || InsideBlockEffects.declaresUpTo(type, Entity.class, "isCollidable", boolean.class);
    }
}
